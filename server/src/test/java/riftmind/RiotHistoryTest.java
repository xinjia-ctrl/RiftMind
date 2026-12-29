package riftmind;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import riftmind.RiotHistory.*;
import riftmind.RiotClient.Reply;

public class RiotHistoryTest {
    @Test public void contract() throws Exception {
        var calls=new ArrayList<String>();
        var service=new RiotHistory(path -> {
            calls.add(path);
            return switch (calls.size()) {
                case 1 -> new Reply(200,"{\"puuid\":\"private-id\"}","");
                case 2 -> new Reply(200,"[\"KR_99\",\"JP1_41\",\"JP1_42\"]","");
                case 3 -> new Reply(404,"","");
                case 4 -> new Reply(200,"""
                    {"info":{"mapId":11,"gameVersion":"16.23.456.1234","gameDuration":1500,"gameStartTimestamp":1700000000000,"queueId":420,"participants":[
                    {"puuid":"other","participantId":6,"teamId":200,"championName":"Camille","teamPosition":"TOP","goldEarned":10240,"item0":3078,"item6":3340},
                    {"puuid":"private-id","participantId":1,"teamId":100,"championName":"Gnar","teamPosition":"TOP","win":true,
                     "physicalDamageTaken":123,"magicDamageTaken":80,"trueDamageTaken":0,"goldEarned":11120,"totalDamageDealtToChampions":16543,"item0":0,
                     "kills":4,"deaths":2,"assists":6,"totalMinionsKilled":180,"neutralMinionsKilled":5}]}}
                    ""","");
                default -> throw new AssertionError(path);
            };
        });
        var api=new RiotApi(service);
        var mvc=MockMvcBuilders.standaloneSetup(api).build();
        String body=mvc.perform(post("/api/v1/riot/history").contentType("application/json")
            .content("{\"riotId\":\"A B#JP1\",\"queue\":420}")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.games.length()").value(1))
            .andExpect(jsonPath("$.games[0].gamePatch").value("16.23"))
            .andExpect(jsonPath("$.games[0].opponent").value("Camille")).andExpect(jsonPath("$.games[0].cs").value(185))
            .andExpect(jsonPath("$.games[0].roster.6.champion").value("Camille"))
            .andExpect(jsonPath("$.games[0].roster.1.team").value(100))
            .andExpect(jsonPath("$.games[0].roster.1.score.physicalTaken").value(123))
            .andExpect(jsonPath("$.games[0].roster.1.score.magicTaken").value(80))
            .andExpect(jsonPath("$.games[0].roster.1.score.trueTaken").value(0))
            .andExpect(jsonPath("$.games[0].roster.1.score.cs").value(185))
            .andExpect(jsonPath("$.games[0].roster.1.score.damage").value(16543))
            .andExpect(jsonPath("$.games[0].roster.1.score.items[0]").value(0))
            .andExpect(jsonPath("$.games[0].roster.6.score.gold").value(10240))
            .andExpect(jsonPath("$.games[0].roster.6.score.cs").doesNotExist())
            .andExpect(jsonPath("$.games[0].roster.6.score.items[0]").value(3078))
            .andExpect(jsonPath("$.games[0].roster.6.score.items[6]").value(3340))
            .andExpect(jsonPath("$.skipped").value(1)).andReturn().getResponse().getContentAsString();
        assertTrue(body.contains("\"player\":1") && body.contains("\"rival\":6"));
        assertFalse(body.contains("private-id"));
        assertNull(RiotHistory.gamePatch(""));
        assertNull(RiotHistory.gamePatch("16.23.bad"));
        String key=tools.jackson.databind.json.JsonMapper.builder().build().readTree(body).path("snapshot").asString();
        assertEquals("JP1_42",service.snapshot(key).get(0).id());
        assertNull(service.snapshot("unknown"));
        assertTrue(calls.get(0).endsWith("/A%20B/JP1"));
        assertTrue(calls.get(1).endsWith("/private-id/ids?start=0&count=5&queue=420"));
        assertTrue(calls.get(2).endsWith("/JP1_41"));
        assertEquals(400,api.history(new Query("bad",0)).getStatusCode().value());
        var query=new Query("abc#JP1",0);
        for(int code : List.of(401,403,404,500)) {
            var error=new RiotHistory(path -> new Reply(code,"",""));
            var response=new RiotApi(error).history(query);
            assertEquals(code==404 ? 404 : code==500 ? 502 : 503,response.getStatusCode().value());
            if (code==401 || code==403) assertTrue(response.getBody().toString().contains("Riot "+code));
        }
        var limited=new RiotHistory(path -> { calls.add(path); return new Reply(429,"","120"); });
        assertEquals(429,new RiotApi(limited).history(query).getStatusCode().value());
        assertEquals(429,new RiotApi(limited).history(query).getStatusCode().value());
        assertEquals(5,calls.size());
        assertEquals(503,new RiotApi(new RiotHistory((RiotClient.Transport)null)).history(query).getStatusCode().value());
    }
    @Test void checkRivalAgainstScore() {
        var score=new Score("TOP",1,0,0,null,null,null,List.of(),null,null,null);
        var game=new Game("JP1_1",1000,900,400,"Gnar","Camille","TOP",false,0,0,0,60,1,6,11,
            Map.of(1,new Pick("Gnar",100),6,new Pick("Camille",200,score)));
        var points=new ArrayList<MatchReview.Point>();
        for(int i=0;i<4;i++) points.add(new MatchReview.Point(300+60*i,1200+i*20,25+i,0,-100*i,i));
        var old=new MatchReview(List.of(),List.of(),List.of(),points);
        var unknown=TacticalReview.check(game,1,old);
        assertTrue(unknown.hypothesis().contains("无法排除"));
        assertTrue(unknown.hypothesis().contains("不支持漏刀"));
        for (int t:List.of(300,480)) {
            var report=new MatchReview(List.of(),List.of(),List.of(),points,List.of(),
                List.of(new MatchReview.Takedown(t,6,2,"KILL")));
            var check=TacticalReview.check(game,1,report);
            assertTrue(check.fact().contains(t==300?"最早在 5:00":"无击杀或助攻"));
            assertTrue(check.hypothesis().contains(t==300?"金额未知":"不支持对手"));
        }
    }

    @Test public void review() throws Exception {
        var service=new RiotHistory(path -> {
            assertEquals("/lol/match/v5/matches/JP1_42/timeline",path);
            return new Reply(200,"""
                {"info":{"frames":[
                  {"timestamp":1200000,"events":[
                    {"type":"CHAMPION_KILL","victimId":9,"timestamp":405000,"killerId":2,"assistingParticipantIds":[1,1,3]},
                    {"type":"CHAMPION_KILL","victimId":8,"timestamp":500000,"killerId":1,"assistingParticipantIds":[1,3]},
                    {"type":"CHAMPION_KILL","victimId":7,"timestamp":600000,"killerId":2},
                    {"type":"CHAMPION_KILL","victimId":2,"timestamp":-1,"killerId":6},
                    {"type":"ITEM_SOLD","participantId":1,"timestamp":1199000,"itemId":1036},
                    {"type":"ITEM_UNDO","participantId":1,"timestamp":1199000,"beforeId":0,"afterId":1036},
                    {"type":"ITEM_UNDO","participantId":1,"timestamp":1199100,"beforeId":3078,"afterId":0}],
                   "participantFrames":{
                    "1":{"totalGold":8500,"minionsKilled":5,"jungleMinionsKilled":130},
                    "6":{"totalGold":8000,"minionsKilled":3,"jungleMinionsKilled":132}}},
                  {"timestamp":1208000,"participantFrames":{
                    "1":{"totalGold":8550,"minionsKilled":5,"jungleMinionsKilled":132}}},
                  {"timestamp":300013,"participantFrames":{
                    "1":{"totalGold":1400,"minionsKilled":2,"jungleMinionsKilled":30},
                    "6":{"totalGold":1600,"minionsKilled":0,"jungleMinionsKilled":36}},
                   "events":[{"type":"ITEM_PURCHASED","participantId":6,"timestamp":100,"itemId":3078},
                             {"type":"ITEM_PURCHASED","participantId":1,"timestamp":101,"itemId":1036},
                             {"type":"ITEM_PURCHASED","participantId":1,"timestamp":102,"itemId":1036},
                             {"type":"ITEM_UNDO","participantId":1,"timestamp":103,"beforeId":1036,"afterId":0},
                             {"type":"ITEM_PURCHASED","participantId":1,"timestamp":104,"itemId":0},
                             {"type":"ITEM_DESTROYED","participantId":1,"timestamp":105,"itemId":1036},
                             {"type":"CHAMPION_KILL","victimId":6,"timestamp":200000},
                             {"type":"CHAMPION_KILL","victimId":1,"timestamp":268999,"killerId":6,
                              "assistingParticipantIds":[7,8,7],"position":{"x":3000,"y":8100}}]},
                  {"timestamp":601000,"participantFrames":{
                    "1":{"totalGold":3300,"minionsKilled":4,"jungleMinionsKilled":64}}},
                  {"timestamp":899500,"participantFrames":{
                    "1":{"totalGold":5010,"minionsKilled":6,"jungleMinionsKilled":96}},
                   "events":[{"type":"CHAMPION_KILL","victimId":1,"timestamp":802000},
                             {"type":"ELITE_MONSTER_KILL","monsterType":"DRAGON","killerTeamId":200,
                              "timestamp":780000,"killerId":6,"position":{"x":9900,"y":4500}},
                             {"type":"ELITE_MONSTER_KILL","monsterType":"OTHER","timestamp":777000}]}
                ]}}
                ""","");
        });
        var api=new RiotApi(service);
        MockMvcBuilders.standaloneSetup(api).build().perform(post("/api/v1/riot/review")
            .contentType("application/json").content("{\"id\":\"JP1_42\",\"player\":1,\"rival\":6}"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.takedowns.length()").value(3))
            .andExpect(jsonPath("$.takedowns[0].actor").value(6))
            .andExpect(jsonPath("$.takedowns[0].victim").value(1))
            .andExpect(jsonPath("$.takedowns[0].seconds").value(268))
            .andExpect(jsonPath("$.takedowns[1].kind").value("ASSIST"))
            .andExpect(jsonPath("$.takedowns[2].kind").value("KILL"))
            .andExpect(jsonPath("$.trades.length()").value(6))
            .andExpect(jsonPath("$.trades[0].ms").value(101))
            .andExpect(jsonPath("$.trades[0].undone").value(false))
            .andExpect(jsonPath("$.trades[1].undone").value(true))
            .andExpect(jsonPath("$.trades[2].kind").value("UNDO_BUY"))
            .andExpect(jsonPath("$.trades[3].undone").value(true))
            .andExpect(jsonPath("$.trades[4].kind").value("UNDO_SELL"))
            .andExpect(jsonPath("$.trades[4].matched").value(true))
            .andExpect(jsonPath("$.trades[5].matched").value(false))
            .andExpect(jsonPath("$.trend.length()").value(3))
            .andExpect(jsonPath("$.trend[0].seconds").value(300))
            .andExpect(jsonPath("$.trend[1].goldDiff").doesNotExist())
            .andExpect(jsonPath("$.trend[2].seconds").value(1200))
            .andExpect(jsonPath("$.trend[2].goldDiff").value(500))
            .andExpect(jsonPath("$.points.length()").value(2))
            .andExpect(jsonPath("$.points[0].goldDiff").value(-200))
            .andExpect(jsonPath("$.points[0].csDiff").value(-4))
            .andExpect(jsonPath("$.points[0].jungle").value(30))
            .andExpect(jsonPath("$.points[1].seconds").value(601))
            .andExpect(jsonPath("$.points[1].cs").value(68))
            .andExpect(jsonPath("$.points[1].goldDiff").doesNotExist())
             .andExpect(jsonPath("$.events.length()").value(3))
            .andExpect(jsonPath("$.events[0].kind").value("DEATH"))
            .andExpect(jsonPath("$.events[0].killer").value(6))
            .andExpect(jsonPath("$.events[0].assists.length()").value(2))
            .andExpect(jsonPath("$.events[0].y").value(8100))
            .andExpect(jsonPath("$.events[1].kind").value("DRAGON"))
            .andExpect(jsonPath("$.events[1].team").value(200))
            .andExpect(jsonPath("$.events[2].x").doesNotExist())
            .andExpect(jsonPath("$.deaths.length()").value(2))
            .andExpect(jsonPath("$.deaths[0]").value(268))
            .andExpect(jsonPath("$.deaths[1]").value(802));
        for (var q:List.of(new ReviewQuery("KR_42",1,6),new ReviewQuery("JP1_42",1,1),
            new ReviewQuery("JP1_42",0,6),new ReviewQuery("JP1_42",1,11)))
            assertEquals(400,api.review(q).getStatusCode().value());
        var solo=(MatchReview)api.review(new ReviewQuery("JP1_42",1,0)).getBody();
        assertNull(solo.points().get(0).csDiff());
        assertEquals(404,api.review(new ReviewQuery("JP1_42",2,0)).getStatusCode().value());
        assertEquals(404,new RiotApi(new RiotHistory(path->new Reply(404,"",""))).review(new ReviewQuery("JP1_42",1,0)).getStatusCode().value());
    }
    @Test public void incremental() {
        var requests=new ArrayList<String>();
        var service=new RiotHistory(path -> {
            requests.add(path);
            if (path.contains("/accounts/")) return new Reply(200,path.endsWith("/A") ?
                "{\"puuid\":\"one\"}" : "{\"puuid\":\"two\"}","");
            if (path.contains("/ids?")) return new Reply(200,"[\"JP1_7\"]","");
            if (path.endsWith("/timeline")) return new Reply(200,"""
                {"info":{"frames":[{"timestamp":300000,"participantFrames":{
                 "1":{"totalGold":1000,"minionsKilled":15,"jungleMinionsKilled":0},
                 "6":{"totalGold":900,"minionsKilled":13,"jungleMinionsKilled":0}}}]}}
                ""","");
            return new Reply(200,"""
                {"info":{"participants":[
                  {"puuid":"one","participantId":1,"championName":"Gnar","win":true},
                  {"puuid":"two","participantId":6,"championName":"Camille","win":false}]}}
                ""","");
        });
        var api=new RiotApi(service);
        for (String tag:List.of("A","A","B")) {
            var res=api.history(new Query("Name#"+tag,0));
            assertEquals(200,res.getStatusCode().value());
            assertTrue(res.getBody().toString().contains(tag.equals("A")?"champion=Gnar":"champion=Camille"));
        }
        assertEquals(2,requests.stream().filter(p->p.endsWith("/JP1_7")).count());
        var first=new ReviewQuery("JP1_7",1,6);
        assertEquals(100,((MatchReview)api.review(first).getBody()).points().get(0).goldDiff());
        assertEquals(200,api.review(first).getStatusCode().value());
        assertEquals(-100,((MatchReview)api.review(new ReviewQuery("JP1_7",6,1)).getBody()).points().get(0).goldDiff());
        assertEquals(2,requests.stream().filter(p->p.endsWith("/timeline")).count());
        var limited=new RiotHistory(path->new Reply(429,"","240"));
        assertEquals("240",new RiotApi(limited).review(first).getHeaders().getFirst("Retry-After"));
    }
    @Test public void cachedTimelineDoesNotWaitForHistory() throws Exception {
        var blocked=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var service=new RiotHistory(path->{
            if (path.endsWith("/timeline")) return new Reply(200,"""
                {"info":{"frames":[{"timestamp":600000,"participantFrames":{
                    "1":{"totalGold":3300,"minionsKilled":64,"jungleMinionsKilled":1}}}]}}
                ""","");
            blocked.countDown();
            release.await(5,TimeUnit.SECONDS);
            return new Reply(404,"","");
        });
        var q=new ReviewQuery("JP1_123",1,0);
        var cached=service.review(q);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var search=pool.submit(()->new RiotApi(service).history(new Query("Name#JP1",0)));
            assertTrue(blocked.await(2,TimeUnit.SECONDS));
            assertSame(cached,pool.submit(()->service.review(q)).get(1,TimeUnit.SECONDS));
            release.countDown();
            assertEquals(404,search.get(2,TimeUnit.SECONDS).getStatusCode().value());
        } finally { release.countDown(); pool.shutdownNow(); }
    }
    public static void main(String[] args) throws Exception {
        var test=new RiotHistoryTest();
        test.contract();
        test.review();
        test.incremental();
        test.cachedTimelineDoesNotWaitForHistory();
    }
}
