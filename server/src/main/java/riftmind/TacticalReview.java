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
    static String drop(MatchReview review) {
        int best=0,run=0;
        String cue="";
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
                cue=clock(start.seconds())+"–"+clock(end.seconds())+" 对位经济差下降 "+best+" 金";
            }
        }
        return cue;
    }
    static String objective(Game game,MatchReview review) {
        var me=game.roster().get(game.player());
        if (me==null || me.team()==0 || review.deaths().size()!=game.deaths()) return "";
        int death=-1;
        for (var e:review.events()) {
            if ("DEATH".equals(e.kind())) { death=e.seconds(); continue; }
            int delay=e.seconds()-death;
            if (death<0 || delay<=0 || delay>60 || !OBJECTIVES.containsKey(e.kind())) continue;
            var killer=game.roster().get(e.killer());
            int team=e.team()!=0?e.team():killer==null?0:killer.team();
            if (team!=0 && team!=me.team())
                return clock(death)+" 阵亡，"+delay+" 秒后敌方拿下"+OBJECTIVES.get(e.kind());
        }
        return "";
    }

    static Card retrieve(CoachTools tools,Catalog catalog,Game game,int number,MatchReview review,
                         String question,ReviewAgent.Memory memory) {
        String id=ReviewAgent.id(game);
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
        boolean pair=!gearQuestion && !"JUNGLE".equals(game.role()) && game.opponent()!=null && !game.opponent().isBlank()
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
        return new Card(number,hero,cue,method,result.patch(),doc.id(),doc.title(),quote,
            "第"+number+"场 · "+hero+"。"+action+task,gear);
    }
}
