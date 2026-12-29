package riftmind;

import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

final class DeepSeekTest {
    static void run(CatalogStore store,Knowledge knowledge) {
        var doc=knowledge.docs(store.current()).get(0);
        var ids=List.of(doc.id());
        var input=new DeepSeek.Input("怎么对线？",ids,null,null,null,null);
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
        assertEquals("先看兵线",coach.ask(new DeepSeek.Input(null,ids,summary,"0:00–5:00",null,null)).text());
        assertEquals(new CloudUsage.Totals(2,0,0,1452,1200,0,0,1452),coach.usage());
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
            null,null,follow,null)).error().contains("频繁"));
        var personal=new DeepSeek(store,knowledge,body->{
            assertTrue(body.contains("个人画像") && body.contains("主力") && body.contains("换血"));
            assertTrue(body.contains("纳尔") && body.contains("上路") && body.contains("团战"));
            assertFalse(body.contains("10分钟平均对位经济差") || body.contains("卡蜜尔"));
            return new DeepSeek.Reply(402,"");
        });
        var profile=new DeepSeek.Personal("Gnar","TOP",2,1,0,null,0,"换血",4,3);
        assertEquals("DeepSeek 余额不足。",personal.ask(new DeepSeek.Input(null,List.of("Camille/打法"),
            null,null,null,profile)).error());
        for (var invalid:List.of(
                new DeepSeek.Personal("Gnar","TOP",1,2,0,null,null,null,0,0),
                new DeepSeek.Personal("Gnar","TOP",2,1,0,0,null,null,0,0),
                new DeepSeek.Personal("Gnar","TOP",2,1,1,100,null,"任意备注",1,1),
                new DeepSeek.Personal("Gnar","TOP",2,1,1,100,null,"防抓",1,2))) {
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->personal.ask(new DeepSeek.Input(null,null,null,null,null,invalid)));
        }
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->personal.ask(new DeepSeek.Input("不允许混用",ids,null,null,null,profile)));
        var denied=new DeepSeek(store,knowledge,body->new DeepSeek.Reply(402,"sensitive"));
        assertEquals("DeepSeek 余额不足。",denied.ask(input).error());
        var missing=new DeepSeek(store,knowledge,(DeepSeek.Transport)null);
        assertTrue(missing.ask(input).error().contains("deepseek.command"));
        assertTrue(coach.ask(new DeepSeek.Input("问题",List.of(doc.id(),"missing"),null,null,null,null)).text().isEmpty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->coach.ask(new DeepSeek.Input("超".repeat(121),ids,null,null,null,null)));
    }
}
