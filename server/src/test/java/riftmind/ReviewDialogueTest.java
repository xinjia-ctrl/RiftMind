package riftmind;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import riftmind.ReviewDialogue.*;

final class ReviewDialogueTest {
    static MatchReview.Event event(int time,String kind,int team) {
        return new MatchReview.Event(time,kind,0,team,List.of(),null,null);
    }
    static void run(CatalogStore store,Knowledge knowledge) throws Exception {
        var g=new RiotHistory.Game("JP1_73",100,1500,400,"XinZhao","Amumu","JUNGLE",false,3,1,2,117,1,6,11,
            Map.of(1,new RiotHistory.Pick("XinZhao",100)));
        var r=new MatchReview(List.of(),List.of(921),List.of(event(440,"DRAGON",100),event(921,"DEATH",0),
            event(961,"RIFTHERALD",200),event(1090,"DRAGON",0)),List.of(
                new MatchReview.Point(601,3450,72,64,-390,null),new MatchReview.Point(960,5000,99,90,null,null)));
        var calls=new AtomicInteger();
        var riot=new RiotHistory((RiotClient.Transport)null) {
            @Override List<Game> snapshot(String key) { return "secret".equals(key)?List.of(g):null; }
            @Override public MatchReview review(ReviewQuery request) {
                assertEquals(new ReviewQuery(g.id(),1,6),request);
                return r;
            }
        };
        var cloud=new DeepSeek(store,knowledge,body->{
            assertFalse(body.contains("JP1_") || body.contains("secret"));
            assertTrue(body.contains("16:01") && body.contains("如果当时不去呢"));
            calls.incrementAndGet();
            return new DeepSeek.Reply(200,"""
                {"choices":[{"message":{"content":"无法判断另一种结果"}}]}
                """);
        });
        var api=new ReviewDialogue(riot,store,cloud);
        var overview=ReviewDialogue.resolve(g,r,"我为什么输了",null);
        assertTrue(overview.advice().contains("无法确定胜负原因"));
        assertTrue(overview.facts().toString().contains("先锋"));
        var dragons=new MatchReview(List.of(),List.of(921),List.of(event(440,"DRAGON",100),
            event(921,"DEATH",0),event(961,"DRAGON",200)));
        var summary=ReviewDialogue.resolve(g,dragons,"为什么输",null);
        assertEquals(new Anchor("小龙",2),ReviewDialogue.resolve(g,dragons,"那条小龙谁拿的",summary.anchor()).anchor());
        assertEquals(new Anchor("小龙",2),ReviewDialogue.resolve(g,dragons,"那波该不该接？",summary.anchor()).anchor());
        assertEquals(new Anchor("小龙",1),ReviewDialogue.resolve(g,dragons,"第一条小龙呢",summary.anchor()).anchor());
        assertNull(ReviewDialogue.resolve(g,r,"那条小龙呢",overview.anchor()).anchor());
        assertNull(ReviewDialogue.resolve(g,dragons,"小龙是谁拿的",summary.anchor()).anchor());
        var dragon=ReviewDialogue.resolve(g,r,"小龙是谁拿的",null);
        assertEquals(2,dragon.choices().size());
        assertNull(dragon.anchor());
        var second=ReviewDialogue.resolve(g,r,dragon.choices().get(1),null);
        assertEquals(new Anchor("小龙",2),second.anchor());
        assertTrue(second.facts().get(0).contains("归属未知"));
        assertEquals(second.anchor(),ReviewDialogue.resolve(g,r,"当时呢",second.anchor()).anchor());
        assertEquals(new Anchor("小龙",1),ReviewDialogue.resolve(g,r,"第一条呢",second.anchor()).anchor());
        assertNull(ReviewDialogue.resolve(g,r,"那波呢",null).anchor());
        assertNull(ReviewDialogue.resolve(g,r,"15分钟经济",second.anchor()).anchor());
        var cs=ReviewDialogue.resolve(g,r,"10分钟补刀",second.anchor());
        assertTrue(cs.facts().get(0).contains("线上 8，野怪 64"));
        var herald=api.answer(new Query("secret",1,"那波先锋团呢",cs.anchor(),false,List.of()));
        assertTrue(herald.facts().toString().contains("敌方拿下") && herald.facts().toString().contains("40 秒"));
        for(var query:List.of(new Query("expired",1,"先锋",null,true,null),
                new Query("secret",1,"第2场先锋",null,true,null),
                new Query("secret",1,"小龙",null,true,null),
                new Query("secret",1,"团战",new Anchor("伪造",1),true,null),
                new Query("secret",1,"先锋",null,true,List.of("一","二","三","四"))))
            assertNull(api.answer(query).model());
        var mvc=MockMvcBuilders.standaloneSetup(api).build();
        var follow=new Query("secret",1,"如果当时不去呢",herald.anchor(),true,List.of("先锋团呢"));
        String payload=tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(follow);
        String path="/api/v1/coach/follow-up";
        mvc.perform(post(path).contentType("application/json").content(payload)).andExpect(status().isForbidden());
        assertEquals(0,calls.get());
        mvc.perform(post(path).contentType("application/json").content(payload)
            .with(req->{req.setLocalPort(8098);return req;}).header("Host","127.0.0.1:8098")
            .header("Origin","http://127.0.0.1:8098").header("X-RiftMind-Cloud","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.anchor.topic").value("先锋"))
            .andExpect(jsonPath("$.model.text").value("无法判断另一种结果"));
        assertEquals(1,calls.get());
    }
}
