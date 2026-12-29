package riftmind;

import java.util.*;
import riftmind.RiotHistory.Game;

/** Local evidence and document selection. Only the numbered exercise is chosen remotely. */
final class TacticalReview {
    record Card(int number,String hero,String cue,String method,String patch,String source,String title,String quote,String exercise,GearReview gear) {}
    private static final Map<String,String> OBJECTIVES=Map.of("DRAGON","小龙","ELDER_DRAGON","远古巨龙",
        "RIFTHERALD","峡谷先锋","HORDE","虚空巢虫","BARON_NASHOR","纳什男爵","ATAKHAN","厄塔汗");
    private static String clock(int seconds) {
        return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }
    record Decline(MatchReview.Point start,MatchReview.Point end) {
        String fact() {
            return clock(start.seconds())+"–"+clock(end.seconds())+" 对位经济差下降 "+
                (start.goldDiff()-end.goldDiff())+" 金";
        }
        boolean contains(int t) { return t>=start.seconds() && t<end.seconds(); }
    }
    static String drop(MatchReview review) {
        var window=decline(review);
        return window==null ? "" : window.fact();
    }
    private static Decline decline(MatchReview review) {
        int best=0,run=0;
        Decline window=null;
        var points=review.trend();
        for (int i=0;i<points.size();i++) {
            var end=points.get(i);
            if (i==0 || points.get(i-1).seconds()/60+1!=end.seconds()/60) run=0;
            run=end.goldDiff()==null?0:run+1;
            if (run<4) continue;
            var start=points.get(i-3);
            int delta=start.goldDiff()-end.goldDiff();
            if (delta>best) {
                best=delta;
                window=new Decline(start,end);
            }
        }
        return window;
    }
    record Resource(String kind,int ordinal,String fact) {}
    static String objective(Game game,MatchReview review) {
        var resource=resource(game,review);
        return resource==null?"":resource.fact();
    }
    static Resource resource(Game game,MatchReview review) {
        var me=game.roster().get(game.player());
        if (me==null || me.team()==0 || review.deaths().size()!=game.deaths()) return null;
        var counts=new HashMap<String,Integer>();
        int death=-1;
        for (var e:review.events()) {
            if ("DEATH".equals(e.kind())) { death=e.seconds(); continue; }
            int ordinal=counts.merge(e.kind(),1,Integer::sum);
            int delay=e.seconds()-death;
            if (death<0 || delay<=0 || delay>60 || !OBJECTIVES.containsKey(e.kind())) continue;
            var killer=game.roster().get(e.killer());
            int team=e.team()!=0?e.team():killer==null?0:killer.team();
            if (team!=0 && team!=me.team())
                return new Resource(e.kind(),ordinal,clock(death)+" 阵亡，"+delay+" 秒后敌方拿下"+OBJECTIVES.get(e.kind()));
        }
        return null;
    }

    record Check(int number,String fact,String hypothesis,String verify,boolean resource) {}
    static Check check(Game game,int number,MatchReview review) {
        String objective=objective(game,review);
        if (!objective.isEmpty()) return new Check(number,objective,
            "可能在队友到位前接战。时间先后不能证明这次阵亡导致丢资源。",
            "回看阵亡前 30 秒，暂停在第一次接触敌人时，数双方能立刻参战的人。若己方少人，标出最后能安全撤离的位置。",true);
        var window=decline(review);
        if (window!=null) return investigate(game,number,review,window);
        if (review.deaths().size()!=game.deaths() || review.deaths().isEmpty()) return null;
        int first=Collections.min(review.deaths());
        return new Check(number,clock(first)+" 首次阵亡",
            "可能在缺少支援时接战，也可能是被迫交战。",
            "从 "+clock(Math.max(0,first-30))+" 回看，确认谁先动手、最近队友能否到场。若被先手，找出第一次看到威胁的时间。",false);
    }

    private static Check investigate(Game game,int number,MatchReview review,Decline window) {
        var facts=new ArrayList<>(List.of(window.fact()));
        Integer a=window.start().csDiff(), b=window.end().csDiff();
        boolean behind=a!=null && b!=null && b<a;
        if (a!=null && b!=null) facts.add("补刀差变化 "+(b-a)+" 刀");
        else facts.add("补刀差缺测");
        long deaths=review.deaths().stream().filter(window::contains).count();
        if (review.deaths().size()==game.deaths()) facts.add("本段阵亡 "+deaths+" 次");
        else facts.add("阵亡记录不完整");
        var rival=game.roster().get(game.rival());
        var score=rival==null?null:rival.score();
        var fights=review.takedowns()==null ? List.<MatchReview.Takedown>of() :
            review.takedowns().stream().filter(t->t.actor()==game.rival()).toList();
        boolean verified=review.takedowns()!=null && score!=null && score.kills()!=null && score.assists()!=null &&
            fights.stream().filter(t->"KILL".equals(t.kind())).count()==score.kills() &&
            fights.stream().filter(t->"ASSIST".equals(t.kind())).count()==score.assists();
        var active=fights.stream().filter(t->window.contains(t.seconds())).toList();
        if (!active.isEmpty()) facts.add("对手本段有 "+active.size()+" 次击杀或助攻记录，最早在 "+clock(active.get(0).seconds()));
        else facts.add(verified?"本段对手无击杀或助攻":"对手击杀与助攻缺少完整记录");
        String farm=a==null || b==null?"补刀数量无法比较。":behind?"补刀差扩大，需核对兵线或营地。":"补刀数量变化不支持漏刀解释。";
        String fight=!active.isEmpty()?"对手参战收益可能有关，具体金额未知。":
            verified?"记录不支持对手在本段通过击杀或助攻获益。":"无法排除对手参战收益。";
        String verify=deaths>0?"回看本段阵亡前的视野和撤退路线。":
            !active.isEmpty()?"回看对手首次参与击杀前双方的位置与资源交换。":
            "检查兵线、野怪和防御塔收益，避免把全部经济差归于单一事件。";
        return new Check(number,String.join("，",facts),farm+fight,verify,false);
    }

    static Card retrieve(CoachTools tools,Catalog catalog,Game game,int number,MatchReview review,
                         String question,ReviewAgent.Memory memory) {
        String id=ReviewSelection.id(game);
        String hero=catalog.hero(id).name();
        String q=Knowledge.normalize(question);
        String loss=review==null?"":drop(review);
        String resource=review==null?"":objective(game,review);
        boolean useMemory=memory!=null && memory.champion().equals(id) && memory.role().equals(game.role())
            && memory.frequentEarly();
        String cue=String.join("；",java.util.stream.Stream.of(loss,resource).filter(s->!s.isEmpty()).toList());
        boolean died=review!=null && !review.deaths().isEmpty() && review.deaths().size()==game.deaths();
        if (cue.isEmpty() && died) cue=clock(review.deaths().get(0))+" 首次阵亡";
        if (useMemory) cue+=(cue.isEmpty()?"":"；")+"历史 "+(memory.windows()==null?memory.games()+" 场中 "+memory.early():"最近 3 场中 "+memory.windows().recentEarly())+" 场前 10 分钟有阵亡";
        if (cue.isEmpty()) cue="按问题和英雄查阅，未使用关键事件";
        boolean gearQuestion=GearReview.requested(q);
        String kind=gearQuestion?"出装":q.contains("连招")?"连招":
            q.contains("团战") || !resource.isEmpty()?"团战":"打法";
        String query=hero+" "+question+" "+cue;
        boolean pair=!gearQuestion && Set.of("TOP","MIDDLE","BOTTOM","UTILITY").contains(game.role()) && game.opponent()!=null && !game.opponent().isBlank()
            && (q.contains("对线") || ("打法".equals(kind) && (useMemory || !loss.isEmpty())));
        Knowledge.Result result=null;
        if (pair) {
            String stage=q.contains("三级")?"三级":q.contains("六级")?"六级":q.contains("撤退")?"撤退":
                useMemory?"开局":!loss.isEmpty()?"撤退":"";
            result=tools.lookup("对线",query+" "+stage,List.of(id,game.opponent()));
        }
        boolean fallback=pair && result.hits().isEmpty();
        if (!pair || fallback) result=tools.lookup(kind,query+" "+kind,List.of(id));
        if (result.hits().isEmpty()) return null;
        var doc=result.hits().get(0);
        if (!id.equals(doc.hero()) || ("对线".equals(doc.kind()) && !game.opponent().equals(doc.other()))) return null;
        String method=(fallback?"未收录该对线，改查通用攻略 · ":"")+("hybrid".equals(result.mode())?"混合检索":"关键词检索");
        String action=!resource.isEmpty()?"回看阵亡前 30 秒，确认资源刷新前队友能否赶到。":
            !loss.isEmpty()?"回看经济回落区间，核对兵线、野怪与参战取舍。":
            died?"回看此前 30 秒，检查队友能否先到。":"下局结束后回看一次交手。";
        String quote=doc.text().substring(0,Math.min(350,doc.text().length()));
        var gear=gearQuestion?GearReview.analyze(catalog,game,review):null;
        String task=switch(doc.kind()) {
            case "团战" -> "下局团战前选定目标，结束后核对一次进场决策。";
            case "出装" -> gear!=null?gear.task():"下局第一次回城时，对照攻略记录选装理由。";
            case "连招" -> "下局找一次换血，回看技能顺序是否符合攻略。";
            case "对线" -> "下局在对应阶段执行一次攻略动作，记录换血结果。";
            default -> useMemory?"下局前 10 分钟每次过河前检查退路，记录能否零阵亡。":
                "下局选一次交手，核对是否执行了攻略里的核心动作。";
        };
        if (ReviewSelection.lossQuestion(question) && !gearQuestion && !useMemory && !"连招".equals(kind)) {
            if (!resource.isEmpty()) task="下局前两次争夺中立资源时，若队友未到就不单独进河道。记录独自先手次数，目标 0 次。";
            else if (!loss.isEmpty()) task="下局前两次离开当前发育区域支援时，各记录一次出发和返回时的补刀差，比较哪次损失更大。";
            else if (died) task="下局前两次主动接战前数双方能到场的人，己方少人就后撤。复盘时统计少打多先手次数，目标 0 次。";
        }
        return new Card(number,hero,cue,method,result.patch(),doc.id(),doc.title(),quote,
            "第"+number+"场 · "+hero+"。"+action+task,gear);
    }
}
