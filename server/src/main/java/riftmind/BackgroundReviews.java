package riftmind;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import riftmind.RiotHistory.*;

@RestController
@RequestMapping("/api/v1/background")
public class BackgroundReviews implements DisposableBean {
    public record Report(Game game, MatchReview timeline, ReviewCoach.Summary stats,
                         ReviewCoach.Result coaching, int from, int to) {}
    public record State(Query query,boolean enabled,long next,long last,int failures,String message,List<Report> reports) {}
    public record Status(State state,boolean running) {}
    private static final State EMPTY=new State(null,false,0,0,0,"尚未开启",List.of());
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private final RiotHistory riot;
    private final ReviewCoach coach;
    private final Path file;
    private final LongSupplier clock;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private State state=EMPTY;
    private long generation;
    private boolean running;
    private boolean damaged;

    @Autowired
    public BackgroundReviews(RiotHistory riot,ReviewCoach coach) {
        this(riot,coach,Path.of(".knowledge","background-v1.json"),System::currentTimeMillis);
    }
    BackgroundReviews(RiotHistory riot,ReviewCoach coach,Path file,LongSupplier clock) {
        this.riot=riot; this.coach=coach; this.file=file; this.clock=clock;
        if (Files.exists(file)) {
            try {
                var saved=JSON.readValue(Files.readAllBytes(file),State.class);
                if (saved==null || saved.query()==null || saved.reports()==null) throw new IOException();
                state=saved;
            } catch (Exception ex) {
                damaged=true;
                state=new State(null,false,0,0,0,"任务文件读取失败，请备份或清除本地任务。",List.of());
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startWorker() {
        worker.scheduleWithFixedDelay(this::tick,1,2,TimeUnit.SECONDS);
    }
    @Override public synchronized void destroy() {
        generation++;
        worker.shutdownNow();
    }
    private void save(State next) {
        try {
            Files.createDirectories(file.getParent());
            var tmp=Files.createTempFile(file.getParent(),"reviews-",".tmp");
            try {
                Files.write(tmp,JSON.writeValueAsBytes(next));
                Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(tmp); }
            state=next;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"无法保存任务");
        }
    }

    @GetMapping
    public synchronized ResponseEntity<Status> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Status(state,running));
    }
    @PostMapping(value="/start",consumes="application/json")
    public synchronized ResponseEntity<Status> start(@RequestBody Query requested) {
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
    @PostMapping(value="/pause",consumes="application/json")
    public synchronized ResponseEntity<Status> pause(@RequestBody Query expected) {
        if (!expected.equals(state.query())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (state.enabled()) {
            save(new State(state.query(),false,0,state.last(),0,"已暂停",state.reports()));
            generation++;
        }
        return status();
    }
    @DeleteMapping(consumes="application/json")
    public synchronized ResponseEntity<Status> clear(@RequestBody Query expected) throws IOException {
        if (!damaged && !expected.equals(state.query())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        Files.deleteIfExists(file);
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
            if (running || !state.enabled() || state.next()>clock.getAsLong()) return;
            running=true;
            token=generation;
            snapshot=state;
        }
        try {
            var history=riot.history(snapshot.query());
            if (!history.getStatusCode().is2xxSuccessful()) { failed(token,history); return; }
            var body=(Map<?,?>)history.getBody();
            int missing=(int)body.get("skipped"), count=0;
            var processed=new HashSet<ReviewQuery>();
            for (var item:(List<?>)body.get("games")) {
                if (!active(token)) return;
                Game g=(Game)item;
                if (g.mapId()!=11 || g.player()<1 || g.player()>10) continue;
                if (snapshot.reports().stream().anyMatch(r->r.game().id().equals(g.id()) && r.game().player()==g.player())) continue;
                var reviewKey=new ReviewQuery(g.id(),g.player(),g.rival());
                if (!processed.add(reviewKey)) continue;
                var response=riot.review(reviewKey);
                if (response.getStatusCode().value()==404) { missing++; continue; }
                if (!response.getStatusCode().is2xxSuccessful()) { failed(token,response); return; }
                if (!active(token)) return;
                MatchReview m=(MatchReview)response.getBody();
                if (m.deaths().size()!=g.deaths()) { missing++; continue; }
                Report report;
                try { report=analyze(g,m); }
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
            try { failed(token,null); }
            catch (RuntimeException disk) {
                synchronized(this) {
                    if (active(token)) state=new State(state.query(),false,0,state.last(),0,"无法写入本地文件，已暂停",state.reports());
                }
            }
        } finally { synchronized(this) { running=false; } }
    }
    private synchronized void failed(long token,ResponseEntity<?> response) {
        if (!active(token)) return;
        int code=response==null?502:response.getStatusCode().value();
        boolean pause=Set.of(400,401,403,404,503).contains(code);
        int attempts=state.failures()+1;
        long delay=Math.min(900,30L<<Math.min(5,attempts-1));
        if (code==429) delay=Math.max(delay,Long.parseLong(response.getHeaders().getFirst("Retry-After")));
        String message=pause ? (code==503?"请检查密钥，重启后恢复任务":"请检查账号和模式") :
            (code==429?"Riot 限流":"同步失败")+"，稍后重试";
        save(new State(state.query(),!pause,pause?0:clock.getAsLong()+delay*1000,state.last(),attempts,message,state.reports()));
    }

    private Report analyze(Game g,MatchReview m) throws IOException {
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
        return new Report(g,m,stats,coach.review(stats).getBody(),from,to);
    }
}
