package riftmind;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import riftmind.RiotHistory.*;

final class ReviewAgentTest {
    static Game game(String id,String champion,boolean win) {
        return new Game(id,100,1500,420,champion,"","JUNGLE",win,2,1,3,180,1,6,11,Map.of());
    }
    static void run(CatalogStore store,Knowledge knowledge) throws Exception {
        assertTrue(ReviewAgent.parsePlan("{\"tools\":[\"时间线\",\"写入\"]}").isEmpty());
        assertEquals(List.of("时间线"),ReviewAgent.parsePlan("{\"tools\":[\"时间线\",\"时间线\"]}"));
        regression(store,knowledge);
        retrieval(store,knowledge);
        var reads=new AtomicInteger();
        var riot=new RiotHistory((Transport)null) {
            @Override List<Game> snapshot(String key) {
                return "secret".equals(key)?List.of(game("JP1_1","Gnar",true),game("JP1_2","XinZhao",false),
                    game("JP1_3","XinZhao",false),game("JP1_4","XinZhao",false)):null;
            }
            @Override public org.springframework.http.ResponseEntity<?> review(ReviewQuery q) {
                reads.incrementAndGet();
                assertTrue(List.of("JP1_2","JP1_3").contains(q.id()));
                if (q.id().equals("JP1_3")) return org.springframework.http.ResponseEntity.notFound().build();
                return org.springframework.http.ResponseEntity.ok(new MatchReview(
                    List.of(new MatchReview.Point(600,3000,60,50,-350,null)),List.of(331),List.of()));
            }
        };
        var calls=new AtomicInteger();
        var cloud=new DeepSeek(store,knowledge,body->{
            assertFalse(body.contains("JP1_") || body.contains("secret") || (calls.get()<2 && body.contains("纳尔")));
            int n=calls.incrementAndGet();
            if (n==2) assertTrue(body.contains("5:31") && body.contains("-350") && body.contains("胜局无样本")
                && body.contains("时间线不可用") && body.contains("赵信（"));
            String text=n==1?"{\"tools\":[\"时间线\",\"胜负对比\",\"英雄攻略\"]}":"请回看第2场";
            return new DeepSeek.Reply(200,tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(
                Map.of("choices",List.of(Map.of("message",Map.of("content",text))),"usage",Map.of("prompt_tokens",45,"completion_tokens",15))));
        });
        var agent=new ReviewAgent(riot,store,knowledge,cloud);
        var out=new ByteArrayOutputStream();
        agent.run(new ReviewAgent.Query("expired","为什么输"),out);
        agent.run(new ReviewAgent.Query("secret","兰博怎么输的"),out);
        assertEquals(0,calls.get());
        out.reset();
        agent.run(new ReviewAgent.Query("secret","我最近玩赵信为什么输？"),out);
        String events=out.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(2,calls.get(),events);
        assertEquals(2,reads.get());
        assertTrue(events.contains("event: done") && events.contains("第2场") && events.contains("[45,15]"));
        assertFalse(events.contains("JP1_") || events.contains("secret"));
        out.reset();
        agent.run(new ReviewAgent.Query("secret","我最近为什么输？下一场优先练什么？"),out);
        assertTrue(out.toString().contains("回退"));
        assertEquals(2,reads.get());
    }

    private static Game sample(String id,boolean win,int deaths) {
        return new Game(id,100,1500,400,"XinZhao","","JUNGLE",win,2,deaths,3,180,1,6,11,Map.of());
    }

    static void regression(CatalogStore store,Knowledge knowledge) throws Exception {
        var win=sample("JP1_2",true,0);
        var loss=sample("JP1_3",false,6);
        var other=sample("JP1_4",true,3);
        assertEquals(List.of(loss,win),ReviewAgent.focus(List.of(loss,sample("JP1_5",false,4),win),true));
        for (var invalid:List.of("仅第3场有记录","{\"choice\":-1}","{\"choice\":3}","{\"choice\":1.2}","{\"choice\":\"1\"}"))
            assertEquals(0,ReviewAgent.choice(invalid,2));
        var riot=new RiotHistory((Transport)null) {
            @Override List<Game> snapshot(String key) {
                return List.of(game("JP1_1","LeeSin",false),win,loss,other);
            }
            @Override public org.springframework.http.ResponseEntity<?> review(ReviewQuery q) {
                boolean won=q.id().equals(win.id());
                if (!won) assertEquals(loss.id(),q.id());
                return org.springframework.http.ResponseEntity.ok(new MatchReview(
                    List.of(new MatchReview.Point(600,3000,60,50,won?411:-390,null)),
                    won?List.of():List.of(331,683,785,921,1025,1096),List.of()));
            }
        };
        var calls=new AtomicInteger();
        var cloud=new DeepSeek(store,knowledge,body->{
            String text=calls.incrementAndGet()==1?"{\"tools\":[\"胜负对比\",\"时间线\"]}":
                "{\"choice\":1,\"extra\":\"仅第3场有记录\"}";
            return new DeepSeek.Reply(200,tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(
                Map.of("choices",List.of(Map.of("message",Map.of("content",text))))));
        });
        var out=new ByteArrayOutputStream();
        new ReviewAgent(riot,store,knowledge,cloud).run(new ReviewAgent.Query("secret","赵信胜负对比"),out);
        var events=out.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(events.contains("仅第3场有记录"));
        var report=tools.jackson.databind.json.JsonMapper.builder().build().readValue(
            events.split("event: report\ndata: ")[1].split("\n")[0],ReviewAgent.Report.class);
        assertEquals("胜局 2 场，场均阵亡 1.5 次。负局 1 场，场均阵亡 6.0 次",report.comparison());
        assertEquals(List.of(2,3,4),report.rows().stream().map(ReviewAgent.Row::number).toList());
        assertEquals("全场零阵亡，10 分钟对位经济差 +411 金",report.rows().get(0).timeline());
        assertEquals("首次阵亡 5:31，10 分钟对位经济差 -390 金",report.rows().get(1).timeline());
        assertEquals("未读取时间线",report.rows().get(2).timeline());
        assertTrue(events.contains("回看此前 30 秒"));
        assertTrue(events.contains("event: citation\ndata: 3") && events.contains("XinZhao/打法"));
        assertTrue(events.indexOf("读取第3场时间线")<events.indexOf("event: card"));
        assertEquals(new ReviewAgent.Observation(false,411,0),report.rows().get(0).sample());
        assertEquals(new ReviewAgent.Observation(true,-390,0),report.rows().get(1).sample());
        assertNull(report.rows().get(2).sample());
        assertNull(ReviewAgent.observe(loss,new MatchReview(
            List.of(new MatchReview.Point(600,3000,60,50,-390,null)),List.of(),List.of())));
        assertNull(ReviewAgent.observe(win,new MatchReview(List.of(),List.of(),List.of())));
        var agent=new ReviewAgent(riot,store,knowledge,cloud);
        for (var invalid:List.of(new ReviewAgent.Memory("Gnar","TOP",3,2,3,-100),
                new ReviewAgent.Memory("XinZhao","TOP",3,2,3,-100),
                new ReviewAgent.Memory("XinZhao","JUNGLE",3,4,3,-100),
                new ReviewAgent.Memory("XinZhao","JUNGLE",3,1,0,100))) {
            out.reset();
            agent.run(new ReviewAgent.Query("secret","赵信",invalid),out);
            assertTrue(out.toString().contains("未调用云端"));
        }
        assertEquals(2,calls.get());
        out.reset();
        var remembered=new DeepSeek(store,knowledge,body->{
            assertTrue(body.contains("本机历史") && body.contains("10 分钟前有阵亡 2 场"));
            assertFalse(body.contains("secret") || body.contains("JP1_"));
            return new DeepSeek.Reply(200,"""
                {"choices":[{"message":{"content":"{}"}}]}
                """);
        });
        new ReviewAgent(riot,store,knowledge,remembered).run(new ReviewAgent.Query("secret","赵信",
            new ReviewAgent.Memory("XinZhao","JUNGLE",3,2,3,-100)),out);
        assertTrue(out.toString().contains("已召回") && out.toString().contains("每次过河前"));
        assertTrue(out.toString().contains("胜局 2 场，场均阵亡 1.5 次"));
    }

    static void retrieval(CatalogStore store,Knowledge knowledge) {
        var catalog=store.current();
        var tools=new CoachTools(knowledge,catalog);
        var points=new ArrayList<MatchReview.Point>();
        for (int v:List.of(-170,-400,-700,-881))
            points.add(new MatchReview.Point(660+60*points.size(),1000,10,0,v,null));
        var game=new Game("JP1_3",100,1101,400,"XinZhao","Amumu","JUNGLE",false,3,1,2,117,1,6,11,
            Map.of(1,new Pick("XinZhao",100),6,new Pick("Amumu",200)));
        var events=List.of(new MatchReview.Event(921,"DEATH",6,0,List.of(),null,null),
            new MatchReview.Event(922,"DRAGON",1,100,List.of(),null,null),
            new MatchReview.Event(961,"RIFTHERALD",6,0,List.of(),null,null));
        var review=new MatchReview(List.of(),List.of(921),events,points);
        var card=TacticalReview.retrieve(tools,catalog,game,3,review,"我最近赵信的资源团",null);
        assertEquals("XinZhao/团战",card.source());
        assertEquals(catalog.hero("XinZhao").guide().get(4),card.quote());
        assertTrue(card.cue().contains("11:00–14:00 对位经济差下降 711 金"));
        assertTrue(card.cue().contains("15:21 阵亡，40 秒后敌方拿下峡谷先锋"));
        assertEquals("XinZhao/出装",TacticalReview.retrieve(tools,catalog,game,3,review,"出装",null).source());
        var score=new Score("JUNGLE",3,1,2,117,8000,5000,List.of(3748,99999,0,0,0,0,3340),3000,6000,20);
        var equipped=new Game("JP1_3",100,1101,400,"XinZhao","Amumu","JUNGLE",false,3,1,2,117,1,6,11,
            Map.of(1,new Pick("XinZhao",100,score),6,new Pick("Amumu",200)));
        var gearCard=TacticalReview.retrieve(tools,catalog,equipped,3,review,"阵容和装备怎么选",null);
        var gear=gearCard.gear();
        assertEquals("XinZhao/出装",gearCard.source());
        assertTrue(gear.inventory().contains("#99999") && !gear.inventory().contains("3340"));
        assertTrue(gear.overlap().contains("巨型九头蛇"));
        assertTrue(gear.encounter().contains("15:21") && gear.encounter().contains("阿木木"));
        assertTrue(gearCard.exercise().contains("补魔抗"));
        var shopping=new MatchReview(List.of(),List.of(),List.of(),List.of(),List.of(
            new MatchReview.Trade(10000,"BUY",3748,true,false),
            new MatchReview.Trade(11000,"UNDO_BUY",3748,false,true),
            new MatchReview.Trade(655000,"BUY",3748,false,false),
            new MatchReview.Trade(660000,"BUY",3748,false,false),
            new MatchReview.Trade(725000,"BUY",3340,false,false)));
        assertEquals("结算物品首次有效购买 · 10:55 巨型九头蛇",GearReview.analyze(catalog,equipped,shopping).purchases());
        assertNull(GearReview.analyze(catalog,game,review));
        var partial=new Score("JUNGLE",3,1,2,117,8000,5000,Arrays.asList(null,0,0,0,0,0,3340),3000,null,20);
        var incomplete=new Game("JP1_3",100,1101,400,"XinZhao","Amumu","JUNGLE",false,3,2,2,117,1,6,11,
            Map.of(1,new Pick("XinZhao",100,partial),6,new Pick("Amumu",200)));
        var sparse=GearReview.analyze(catalog,incomplete,review);
        assertEquals("数据缺失",sparse.inventory());
        assertEquals("",sparse.encounter());
        assertEquals("承伤明细不足",sparse.pressure());
        assertFalse(sparse.task().contains("护甲"));
        points.remove(1);
        assertEquals("",TacticalReview.drop(review));
        assertEquals("",TacticalReview.objective(game,new MatchReview(List.of(),List.of(),events)));
        var lane=new Game("JP1_4",100,1101,400,"Gnar","Camille","TOP",false,3,0,2,117,1,6,11,Map.of());
        var matchup=TacticalReview.retrieve(tools,catalog,lane,4,null,"对线六级",null);
        assertEquals("Gnar/vs/Camille/2",matchup.source());
        var unseen=new Game("JP1_5",100,1101,400,"Gnar","Unknown","TOP",false,3,0,2,117,1,6,11,Map.of());
        var fallback=TacticalReview.retrieve(tools,catalog,unseen,5,null,"对线",null);
        assertTrue(fallback.method().contains("未收录"));
        assertEquals("Gnar/打法",fallback.source());
        var history=new ReviewAgent.Memory("Gnar","TOP",4,3,0,null);
        assertEquals("Gnar/vs/Camille/0",TacticalReview.retrieve(tools,catalog,lane,4,null,"怎么练",history).source());
        assertFalse(TacticalReview.retrieve(tools,catalog,game,3,review,"怎么练",history).cue().contains("历史"));
    }
}
