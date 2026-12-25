package riftmind;

import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

final class DeepSeekTest {
    static void run(CatalogStore store,Knowledge knowledge) {
        var doc=knowledge.docs(store.current()).get(0);
        var ids=List.of(doc.id());
        var input=new DeepSeek.Input("怎么对线？",ids,null,null,null);
        var coach=new DeepSeek(store,knowledge,body->{
            assertTrue(body.contains("deepseek-flash") && body.contains("disabled") && body.contains("600"));
            assertTrue(body.contains(doc.title()));
            assertTrue(body.contains("怎么对线") || body.contains("windowDeaths"));
            return new DeepSeek.Reply(200,"""
                {"choices":[{"message":{"content":"先看兵线"},"finish_reason":"length"}],
                 "usage":{"prompt_tokens":726,"completion_tokens":600}}
                """);
        });
        assertEquals(new DeepSeek.Answer("先看兵线",726,600,true,""),coach.ask(input));
        var summary=new ReviewCoach.Summary("Gnar","","TOP",2,1,4,1,0,200,-3,5,1,true);
        assertEquals("先看兵线",coach.ask(new DeepSeek.Input(null,ids,summary,"0:00–5:00",null)).text());
        var catalog=store.current();
        var previous=new Coach.Context("Gnar","Camille","LeeSin");
        var swapped=Coach.resolve(catalog,"换边看开局",previous);
        assertEquals(new Coach.Context("Camille","Gnar",null),swapped);
        var follow=Coach.resolve(catalog,"那六级后呢",previous);
        var contextual=new DeepSeek(store,knowledge,body->{
            var json=tools.jackson.databind.json.JsonMapper.builder().build();
            var data=json.readTree(json.readTree(body).path("messages").path(1).path("content").asString());
            assertEquals("纳尔",data.path("我方").asString());
            assertEquals("卡蜜尔",data.path("对手").asString());
            assertEquals("李青",data.path("敌方打野").asString());
            assertTrue(data.path("攻略").path(0).asString().contains("六级"));
            return new DeepSeek.Reply(429,"");
        });
        assertTrue(contextual.ask(new DeepSeek.Input("那六级后呢",List.of("Gnar/vs/Camille/2","Gnar/出装"),
            null,null,follow)).error().contains("频繁"));
        var denied=new DeepSeek(store,knowledge,body->new DeepSeek.Reply(402,"sensitive"));
        assertEquals("DeepSeek 余额不足。",denied.ask(input).error());
        var missing=new DeepSeek(store,knowledge,(DeepSeek.Transport)null);
        assertTrue(missing.ask(input).error().contains("deepseek.command"));
        assertTrue(coach.ask(new DeepSeek.Input("问题",List.of(doc.id(),"missing"),null,null,null)).text().isEmpty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->coach.ask(new DeepSeek.Input("超".repeat(121),ids,null,null,null)));
    }
}
