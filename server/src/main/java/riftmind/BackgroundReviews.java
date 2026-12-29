package riftmind;

import java.io.IOException;
import java.util.*;
import java.util.function.LongSupplier;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import riftmind.RiotHistory.*;

public class BackgroundReviews {
    public record Report(Game game, MatchReview timeline, ReviewCoach.Summary stats,
                         ReviewCoach.Result coaching, int from, int to) {}
    public record State(Query query,boolean enabled,long next,long last,int failures,String message,List<Report> reports) {}
    public record Status(State state,boolean running) {}
    private static final State EMPTY=new State(null,false,0,0,0,"尚未开启",List.of());
    private final RiotHistory riot;
    private final ReviewCoach coach;
    private final BackgroundReviewStore store;
    private final LongSupplier clock;
    private boolean stopped;
    private State state=EMPTY;
    private long generation;
    private boolean running;
    private boolean damaged;

    BackgroundReviews(RiotHistory riot,ReviewCoach coach,BackgroundReviewStore store,LongSupplier clock) {
        this.riot=riot; this.coach=coach; this.store=store; this.clock=clock;
        try { state=store.load().orElse(EMPTY); }
        catch (IOException | RuntimeException ex) {
            damaged=true;
            state=new State(null,false,0,0,0,"任务文件读取失败，请备份或清除本地任务。",List.of());
        }
    }

    // Invalidate in-flight results without changing the persisted resume flag.
    synchronized void stopWorker() {
        stopped=true;
        generation++;
    }

    private void save(State next) {
        try {
            store.save(next);
            state=next;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"无法保存任务");
        }
    }

    public synchronized Status status() {
        return new Status(state,running);
    }
    public synchronized Status start(Query requested) {
        String id=Objects.toString(requested.riotId(),"").strip();
        if (!id.matches("[^#]{1,64}#[^#]{1,64}") || Arrays.stream(id.split("#")).anyMatch(String::isBlank) || !Set.of(0,420,440).contains(requested.queue()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Query q=new Query(id,requested.queue());
        if (damaged || (state.query()!=null && !q.equals(state.query())))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"请先清除原任务");
        if (!state.enabled()) {
            save(new State(q,true,clock.getAsLong(),state.last(),0,"等待同步",state.reports()));
            generation++;
        }
        return status();
    }
    public synchronized Status pause(Query expected) {
        if (!expected.equals(state.query())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (state.enabled()) {
            save(new State(state.query(),false,0,state.last(),0,"已暂停",state.reports()));
            generation++;
        }
        return status();
    }
    public synchronized Status clear(Query expected) throws IOException {
        if (!damaged && !expected.equals(state.query())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        store.clear();
        generation++;
        damaged=false;
        state=EMPTY;
        return status();
    }

    private synchronized boolean active(long token) { return generation==token && state.enabled(); }
    void tick() {
        final long token;
        final State snapshot;
        synchronized(this) {
            if (stopped || running || !state.enabled() || state.next()>clock.getAsLong()) return;
            running=true;
            token=generation;
            snapshot=state;
        }
        try {
            var history=riot.history(snapshot.query());
            int missing=history.skipped(), count=0;
            var processed=new HashSet<ReviewQuery>();
            for (Game g:history.games()) {
                if (!active(token)) return;
                if (g.mapId()!=11 || g.player()<1 || g.player()>10) continue;
                if (snapshot.reports().stream().anyMatch(r->r.game().id().equals(g.id()) && r.game().player()==g.player())) continue;
                var reviewKey=new ReviewQuery(g.id(),g.player(),g.rival());
                if (!processed.add(reviewKey)) continue;
                MatchReview m;
                try { m=riot.review(reviewKey); }
                catch (RiotClient.Failure ex) {
                    if (ex.status!=404) throw ex;
                    missing++;
                    continue;
                }
                if (!active(token)) return;
                if (m.deaths().size()!=g.deaths()) { missing++; continue; }
                Report report;
                try { report=analyze(g,m,coach); }
                catch (ResponseStatusException ex) {
                    if (ex.getStatusCode().is4xxClientError()) { missing++; continue; }
                    throw ex;
                }
                synchronized(this) {
                    if (!active(token)) return;
                    var reports=new ArrayList<>(state.reports());
                    reports.add(report);
                    reports.sort(Comparator.comparingLong((Report r)->r.game().started()).reversed());
                    save(new State(state.query(),true,state.next(),state.last(),state.failures(),"正在复盘",
                        List.copyOf(reports.subList(0,Math.min(50,reports.size())))));
                    count++;
                }
            }
            synchronized(this) {
                if (!active(token)) return;
                long now=clock.getAsLong();
                save(new State(state.query(),true,now+180000,now,0,"新增 "+count+" 份报告"+
                    (missing>0?"，"+missing+" 场数据不完整":""),state.reports()));
            }
        } catch (Exception failure) {
            try { failed(token,failure instanceof RiotClient.Failure ex ? ex : null); }
            catch (RuntimeException disk) {
                synchronized(this) {
                    if (active(token)) state=new State(state.query(),false,0,state.last(),0,"无法写入本地文件，已暂停",state.reports());
                }
            }
        } finally { synchronized(this) { running=false; } }
    }
    private synchronized void failed(long token,RiotClient.Failure response) {
        if (!active(token)) return;
        int code=response==null?502:response.status;
        boolean pause=Set.of(400,401,403,404,503).contains(code);
        int attempts=state.failures()+1;
        long delay=Math.min(900,30L<<Math.min(5,attempts-1));
        if (code==429) delay=Math.max(delay,response.retry);
        String message=pause ? (code==503?"请检查密钥，重启后恢复任务":"请检查账号和模式") :
            (code==429?"Riot 限流":"同步失败")+"，稍后重试";
        save(new State(state.query(),!pause,pause?0:clock.getAsLong()+delay*1000,state.last(),attempts,message,state.reports()));
    }

    static Report analyze(Game g,MatchReview m,ReviewCoach coach) throws IOException {
        int from=0,to=Math.min(900,g.seconds()),drop=0;
        Integer cs=null;
        for (int i=1;i<m.points().size();i++) {
            var a=m.points().get(i-1);
            var b=m.points().get(i);
            if (a.goldDiff()==null || b.goldDiff()==null || a.goldDiff()-b.goldDiff()<=drop) continue;
            drop=a.goldDiff()-b.goldDiff();
            from=a.seconds(); to=b.seconds();
            cs=a.csDiff()==null || b.csDiff()==null?null:b.csDiff()-a.csDiff();
        }
        int deaths=0,objectives=0;
        int team=g.roster().get(g.player()).team();
        for (var event:m.events()) {
            if (event.seconds()<from || event.seconds()>=to) continue;
            if ("DEATH".equals(event.kind())) { deaths++; continue; }
            int owner=event.team();
            if (owner==0 && g.roster().containsKey(event.killer())) owner=g.roster().get(event.killer()).team();
            if (team!=0 && owner!=0 && owner!=team) objectives++;
        }
        var stats=new ReviewCoach.Summary(g.champion(),g.opponent(),g.role(),g.kills(),g.deaths(),g.assists(),
            deaths,objectives,drop,cs,0,0,m.deaths().stream().anyMatch(t->t<600));
        return new Report(g,m,stats,coach.review(stats),from,to);
    }
}
