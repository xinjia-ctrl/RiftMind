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
}
