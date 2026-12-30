package riftmind;

import riftmind.agent.ReviewTools;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReviewInvestigationTest {
    private final RiotHistory.Game game=new RiotHistory.Game("JP1_99",100,1500,420,"Gnar","","TOP",true,2,1,3,180,1,6,11,
        Map.of(1,new RiotHistory.Pick("Gnar",100),6,new RiotHistory.Pick("Camille",200)));
    private MatchReview.Event dragon(int time,int killer) {
        return new MatchReview.Event(time,"DRAGON",killer,0,List.of(),null,null);
    }

    @Test void localDrillsIncludePostMatchChecks() throws Exception {
        var env=new org.springframework.mock.env.MockEnvironment();
        try (var store=new CatalogStore(env)) {
            var coach=new ReviewCoach(store,new Knowledge(store,new BattleCards(store),new VectorIndex(env)));
            for (String role:List.of("TOP","JUNGLE")) {
                for (int objectives:List.of(0,1)) {
                    var summary=new ReviewCoach.Summary("Gnar","",role,1,0,1,0,objectives,0,null,0,0,false);
                    var advice=coach.review(summary).advice();
                    assertTrue(advice.action().contains("记录"),advice.action());
                    assertEquals("Gnar",advice.source().hero());
                }
            }
        }
    }

    @Test void patchCautionsUseOriginalGameNumber() {
        assertEquals("",ReviewTeam.patchCaution(2,"16.24","16.24.1"));
        assertTrue(ReviewTeam.patchCaution(5,"16.2","16.24.1").startsWith("第5场 对局版本 16.2 与攻略版本 16.24 不一致"));
        assertTrue(ReviewTeam.patchCaution(1,null,"16.24.1").contains("对局版本未知"));
        assertTrue(ReviewTeam.patchCaution(1,"16.24","bad").contains("攻略版本未知"));
    }

    @Test void resourceWindowIsStrictAndUnknownOwnersStayUnknown() {
        var events=List.of(dragon(600,6),dragon(660,6),dragon(661,6),dragon(690,1),dragon(710,0));
        var fact=ReviewInvestigation.examine("控龙",game,2,new MatchReview(List.of(),List.of(600),events));
        assertTrue(fact.contains("我方 1，敌方 3，归属未知 1") && fact.contains("1/3"),fact);
        assertFalse(fact.contains(game.id()));
        var partial=ReviewInvestigation.examine("资源",game,2,new MatchReview(List.of(),List.of(),events));
        assertTrue(partial.contains("记录不完整") && !partial.contains("0/3"));
    }

    @Test void stableCsContradictsFarmLossAndMissingChannelsStayUnknown() {
        var points=new ArrayList<MatchReview.Point>();
        for(int i=0;i<4;i++) points.add(new MatchReview.Point(300+i*60,2000,30,0,-100*i,2));
        var review=new MatchReview(List.of(),List.of(900),List.of(),points);
        var fact=ReviewInvestigation.examine("经济",game,1,review);
        assertTrue(fact.contains("下降 300 金") && fact.contains("不支持漏刀") && fact.contains("无法排除"),fact);
        points.remove(1);
        assertTrue(ReviewInvestigation.examine("发育",game,1,review).contains("缺测"));
    }

    @Test void rejectAmbiguousModelPlans() {
        assertTrue(ReviewTools.parsePlan("{\"tools\":[\"时间线\"],\"tools\":[\"英雄攻略\"]}").isEmpty());
        assertTrue(ReviewTools.parsePlan("{\"tools\":[\"时间线\"]} {}").isEmpty());
    }

    @Test void modelCannotScheduleLocalFollowUpOrRepeatIt() {
        var tools=new ReviewTools(f->{},f->f.add("时间线"),f->{},f->f.add("已核对"));
        assertFalse(tools.options(true).contains(ReviewTools.VERIFY));
        assertThrows(IllegalStateException.class,()->tools.execute(ReviewTools.VERIFY));
        tools.execute("时间线");
        assertEquals(List.of("已核对"),tools.execute(ReviewTools.VERIFY));
        assertThrows(IllegalArgumentException.class,()->tools.execute(ReviewTools.VERIFY));
        assertTrue(ReviewTools.parsePlan("{\"tools\":[\"交叉核对\"]}").isEmpty());
    }
}
