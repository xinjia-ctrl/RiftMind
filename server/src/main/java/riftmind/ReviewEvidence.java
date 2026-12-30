package riftmind;

import riftmind.agent.ReviewTools;
import riftmind.review.EventSink;

import java.io.*;
import java.util.*;
import riftmind.RiotHistory.Game;
import riftmind.ReviewAgent.*;
import riftmind.ReviewTeam.*;

final class ReviewEvidence {
    private final RiotHistory riot;
    private final Knowledge knowledge;
    private final ReviewSelection.Sample sample;
    private final EventSink out;
    private final Analysis analysis;
    private final List<Game> focus;
    private final Map<String,MatchReview> reviews=new HashMap<>();
    private final List<TacticalReview.Card> cards=new ArrayList<>();
    private final Map<Integer,Row> timelines=new HashMap<>();

    // One instance per run. All tools operate on the same selected games.
    ReviewEvidence(RiotHistory riot,Knowledge knowledge,ReviewSelection.Sample sample,
                   boolean comparing,EventSink out) throws IOException {
        this.riot=riot;
        this.knowledge=knowledge;
        this.sample=sample;
        this.out=out;
        var games=sample.games();
        var analyst=new Results();
        analysis=analyst.ask(new MatchTask(games,sample.numbers(),sample.names(),comparing));
        focus=sample.losses()?games.stream().filter(g->!g.win()).limit(5).toList():analysis.focus();
        out.emit("agent",new Progress(analyst.getName(),games.size()+" 场 · "+analysis.comparison()));
    }

    ReviewTools tools() {
        return new ReviewTools(facts->facts.add(analysis.comparison()),this::timelines,this::guides,this::verify);
    }

    private void verify(List<String> facts) {
        for (var game:focus) {
            var review=reviews.get(game.id());
            if (review==null) continue;
            String fact=ReviewInvestigation.examine(sample.question(),game,sample.numbers().get(game.id()),review);
            if (!fact.isEmpty()) facts.add(fact);
        }
        if (reviews.isEmpty()) facts.add("时间线均不可用，仅依据结算，不推断事件");
        else if (facts.isEmpty()) facts.add("现有记录没有更多可核对的经济回落或资源线索");
        facts.replaceAll(fact->"交叉核对 · "+fact);
    }

    private void timelines(List<String> facts) throws IOException {
        var numbers=sample.numbers();
        var names=sample.names();
        for (var game:focus) {
            if (out.interrupted() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int number=numbers.get(game.id());
            out.emit("step","读取第"+number+"场时间线");
            String detail=timeline(game);
            var review=reviews.get(game.id());
            timelines.put(number,new Row(number,names.get(game.id()),game.win(),game.deaths(),detail,
                review==null?null:observe(game,review)));
            facts.add("第"+number+"场 "+detail);
        }
        out.emit("agent",new Progress("时间线核对",reviews.size()+" / "+focus.size()+" 场可用"));
    }

    private void guides(List<String> facts) throws IOException {
        var catalog=sample.catalog();
        var numbers=sample.numbers();
        var previous=sample.query().previous();
        var question=sample.question();
        var memory=sample.query().memory();
        var tactics=new Tactics(catalog,knowledge);
        var situations=focus.stream().filter(g->!sample.losses() || reviews.containsKey(g.id()))
            .limit(2).map(g->new Situation(g,numbers.get(g.id()),reviews.get(g.id()))).toList();
        var advice=tactics.ask(new TacticsTask(situations,previous==null?question:question+" "+previous.kind(),memory));
        facts.addAll(advice.facts());
        cards.addAll(advice.cards());
        for (var card:cards) out.emit("card",card);
        out.emit("agent",new Progress(tactics.getName(),cards.isEmpty()?"未命中攻略，转用战绩证据":
            "匹配 "+cards.size()+" 条攻略 · "+String.join("、",cards.stream().map(c->"第"+c.number()+"场").toList())));
    }

    record Findings(Report report,List<TacticalReview.Card> cards) {}

    Findings finish(ReviewTools registry) throws IOException {
        var games=sample.games();
        var numbers=sample.numbers();
        if (cards.isEmpty() && !registry.executed("英雄攻略"))
            out.emit("agent",new Progress("战术分析","本次未调度，直接使用战绩证据"));
        var reportRows=analysis.rows().stream().map(row->timelines.getOrDefault(row.number(),row)).toList();
        long lost=games.stream().filter(g->!g.win()).count();
        long checked=games.stream().filter(g->!g.win() && reviews.containsKey(g.id())).count();
        String coverage="结算 "+games.size()+" 场 · 时间线 "+reviews.size()+"/"+games.size()+" 场"
            +(lost==0?" · 无负局":" · 负局时间线 "+checked+"/"+lost+" 场");
        if (reviews.size()<games.size()) coverage+="。未读到时间线的场次仅计结算";
        var checks=focus.stream().filter(g->!g.win() && reviews.containsKey(g.id()))
            .map(g->TacticalReview.check(g,numbers.get(g.id()),reviews.get(g.id())))
            .filter(Objects::nonNull).toList();
        var report=new Report(analysis.comparison(),reportRows,analysis.caution(),coverage,checks);
        out.emit("report",report);
        return new Findings(report,List.copyOf(cards));
    }

    static Observation observe(Game g,MatchReview review) {
        if (g.started()<=0 || !ReviewSelection.ROLES.containsKey(g.role()) || review.deaths().size()!=g.deaths()) return null;
        var ten=review.points().stream().filter(p->p.seconds()>=600 && p.seconds()<660).findFirst();
        if (ten.isEmpty()) return null;
        var me=g.roster().get(g.player());
        long multi=review.events().stream().filter(e->"DEATH".equals(e.kind()) && me!=null)
            .filter(e->java.util.stream.Stream.concat(java.util.stream.Stream.of(e.killer()),e.assists().stream())
                .distinct().map(g.roster()::get).filter(p->p!=null && p.team()!=me.team()).count()>=2).count();
        int objectives=0, secured=0;
        boolean exposed=false;
        for (var event:review.events()) {
            if ("DEATH".equals(event.kind()) || me==null || me.team()==0) continue;
            var killer=g.roster().get(event.killer());
            int owner=event.team()!=0?event.team():killer==null?0:killer.team();
            if (owner==0) continue;
            objectives++;
            if (owner==me.team()) secured++;
            if (review.deaths().stream().anyMatch(t->t<event.seconds() && event.seconds()-t<=60)) exposed=true;
        }
        return new Observation(review.deaths().stream().anyMatch(t->t<600),ten.get().goldDiff(),multi,
            ten.get().csDiff(),objectives,secured,exposed);
    }

    private String timeline(Game g) throws InterruptedIOException {
        var query=new RiotHistory.ReviewQuery(g.id(),g.player(),g.rival());
        MatchReview review;
        try {
            try { review=riot.review(query); }
            catch (RiotClient.Failure ex) {
                if (ex.status!=502) throw ex;
                if (out.interrupted() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                review=riot.review(query);
            }
        } catch (RiotClient.Failure ex) {
            return "时间线不可用（"+ex.status+"），不推断具体事件";
        }
        reviews.put(g.id(),review);
        var first=review.deaths().stream().min(Integer::compareTo);
        String death=review.deaths().size()!=g.deaths()?"阵亡记录不完整":
            first.map(t->"首次阵亡 "+String.format(Locale.ROOT,"%d:%02d",t/60,t%60)).orElse("全场零阵亡");
        String gap=review.points().stream().filter(p->p.seconds()>=600 && p.seconds()<660 && p.goldDiff()!=null)
            .map(p->"10 分钟对位经济差 "+(p.goldDiff()>0?"+":"")+p.goldDiff()+" 金").findFirst().orElse("缺少 10 分钟对位经济差");
        return death+"，"+gap;
    }
}
