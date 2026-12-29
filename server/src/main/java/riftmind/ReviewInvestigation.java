package riftmind;

import java.util.*;
import riftmind.RiotHistory.Game;

/** Follow leads in the current request's cache. Never fetch another match. */
final class ReviewInvestigation {
    private ReviewInvestigation() {}

    static boolean resources(String question) {
        return question.matches("(?s).*(资源|小龙|大龙|男爵|先锋|巢虫|远古龙|厄塔汗|控龙|丢龙).*");
    }

    static boolean economy(String question) {
        return question.matches("(?s).*(经济|补刀|漏刀|发育|转折).*");
    }

    static String examine(String question,Game game,int number,MatchReview review) {
        var leads=new ArrayList<String>();
        if (resources(question) || !TacticalReview.objective(game,review).isEmpty())
            leads.add(objectives(game,review));
        var window=TacticalReview.decline(review);
        if (window!=null && (economy(question) || leads.isEmpty())) {
            var check=TacticalReview.investigate(game,number,review,window);
            leads.add(check.fact()+"。"+check.hypothesis());
        } else if (window==null && economy(question)) {
            var ten=review.points().stream().filter(p->p.seconds()>=600 && p.seconds()<660).findFirst();
            String cs=ten.filter(p->p.csDiff()!=null).map(p->"10 分钟对位补刀差 "+p.csDiff()+" 刀")
                .orElse("10 分钟对位补刀差缺测");
            leads.add(cs+"，未定位到连续三分钟的经济回落，不能据此判定漏刀原因");
        }
        return leads.isEmpty()?"":"第"+number+"场 · "+String.join("。",leads);
    }

    private static String objectives(Game game,MatchReview review) {
        var me=game.roster().get(game.player());
        int ours=0,theirs=0,unknown=0,preceded=0;
        boolean complete=game.deaths()==review.deaths().size();
        for (var event:review.events()) {
            if ("DEATH".equals(event.kind())) continue;
            var killer=game.roster().get(event.killer());
            int team=event.team()!=0?event.team():killer==null?0:killer.team();
            if (me==null || me.team()==0 || team==0) unknown++;
            else if (me.team()==team) ours++;
            else {
                theirs++;
                if (complete && review.deaths().stream().anyMatch(t->t<event.seconds() && event.seconds()-t<=60))
                    preceded++;
            }
        }
        if (ours+theirs+unknown==0) return "时间线未记录史诗野怪事件，无法核对资源归属";
        String summary="史诗野怪事件 · 我方 "+ours+"，敌方 "+theirs+"，归属未知 "+unknown;
        if (!complete) return summary+"；阵亡记录不完整，无法核对先后";
        if (theirs==0) return summary;
        return summary+"。敌方获取前 60 秒内本人有阵亡的事件 "+preceded+"/"+theirs+"，仅为时间关联";
    }
}
