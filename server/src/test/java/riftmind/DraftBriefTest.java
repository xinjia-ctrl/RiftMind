package riftmind;

import riftmind.knowledge.Doc;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;

final class DraftBriefTest {
    static void run(CatalogStore store,BattleCards cards,Knowledge knowledge,MockMvc mvc) throws Exception {
        String draft="""
            {"ally":"Gnar","enemy":"Udyr","lane":1,"allies":["Caitlyn","JarvanIV","Orianna","Lulu"],
            "opponents":["Syndra","Vi","MissFortune"],"jungler":"Vi","inferred":true}
            """;
        String url="/api/v1/draft/brief";
        var c=store.current();
        var coach=new Coach(store,knowledge,null);
        for (String id:java.util.List.of("Gnar","Rumble","Camille")) {
            assertEquals(10,c.matches(id,"").size());
            assertEquals(3,c.hero(id).bans().size());
            for (var ban:c.hero(id).bans()) {
                assertFalse(c.matches(id,ban.target()).isEmpty());
                assertTrue(c.hero(id).picks().stream().anyMatch(p->p.ours().equals(ban.target())));
            }
        }
        // 使用同一份目录核对所有对线，避免作战卡和教练各自维护独立文案。
        var docs=knowledge.docs(c).stream().filter(d->d.kind().equals("对线"))
            .collect(java.util.stream.Collectors.toMap(Doc::id,Doc::text));
        for (var m:c.snapshot().matches()) {
            var result=new DraftBrief(store,cards,null).brief(new DraftBrief.Input(m.ally(),m.enemy(),0,
                java.util.List.of(),java.util.List.of(),"",false));
            assertEquals(m,result.card().matchup());
            for(int i=0;i<4;i++) assertEquals(m.steps().get(i),docs.get(m.ally()+"/vs/"+m.enemy()+"/"+i));
        }
        var mapper=tools.jackson.databind.json.JsonMapper.builder().build();
        var match=c.matches("Gnar","Udyr").get(0);
        assertEquals(match,cards.card("Gnar","Udyr","").matchup());
        var out=new java.io.ByteArrayOutputStream();
        coach.ask(new Coach.Question("纳尔打乌迪尔怎么打",null),false).publish(new Sse(out));
        String answer=mapper.readValue(out.toString(java.nio.charset.StandardCharsets.UTF_8)
            .split("event: extract\ndata: ",2)[1].split("\n",2)[0],String.class);
        int position=-1;
        for (String step:match.steps()) {
            assertTrue(answer.indexOf(step)>position,answer);
            position=answer.indexOf(step);
        }
        out.reset();
        coach.ask(new Coach.Question("纳尔打乌迪尔六级后",null),false).publish(new Sse(out));
        String stage=out.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(stage.contains(match.steps().get(2)) && !stage.contains(match.steps().get(0)));
        mvc.perform(post(url).contentType("application/json").content(draft))
            .andExpect(status().isOk()).andExpect(jsonPath("$.ours.length()").value(5))
            .andExpect(jsonPath("$.theirs.length()").value(4))
            .andExpect(jsonPath("$.jungle").value("蔚（推测）"))
            .andExpect(jsonPath("$.card.gank").value(containsString("蓄拳")))
            .andExpect(jsonPath("$.card.matchup.steps").value(match.steps()))
            .andExpect(jsonPath("$.laneAdvice").value(containsString("乌迪尔")))
            .andExpect(jsonPath("$.win").value(containsString("厄运小姐")))
            .andExpect(jsonPath("$.fight").value(containsString("奥莉安娜")))
            .andExpect(jsonPath("$.fight").value(containsString("嘉文四世")))
            .andExpect(jsonPath("$.adjust").value(containsString("辛德拉")))
            .andExpect(jsonPath("$.items[1]").value("三相之力"));
        mvc.perform(post(url).contentType("application/json").content("""
            {"ally":"DrMundo","enemy":"Gwen","lane":1,"allies":[],"opponents":[]}
            """)).andExpect(status().isOk()).andExpect(jsonPath("$.card.matchup.steps").isNotEmpty())
            .andExpect(jsonPath("$.jungle").value("未知"));
        for (var bad:java.util.List.of(draft.replace("Caitlyn","Gnar"),draft.replace("Vi\",","Gnar\","),
                draft.replace("Syndra","Lulu"),draft.replace("\"Lulu\"","\"Lulu\",\"Gwen\""),
                draft.replace("\"jungler\":\"Vi\"","\"jungler\":\"LeeSin\"")))
            mvc.perform(post(url).contentType("application/json").content(bad)).andExpect(status().isBadRequest());
        var calls=new int[1];
        var fake=new DeepSeek(store,knowledge,body->{
            calls[0]++;
            for(var key:java.util.List.of("纳尔","乌迪尔","嘉文四世","辛德拉","蓄拳","三相之力","推测"))
                assertTrue(body.contains(key),key);
            return new DeepSeek.Reply(200,"""
                {"choices":[{"message":{"content":"先控怒气，再配合嘉文四世。"}}]}
                """);
        });
        var api=MockMvcBuilders.standaloneSetup(new DraftBrief(store,cards,fake)).build();
        String analysis="/api/v1/draft/analysis";
        api.perform(post(analysis).contentType("application/json").content(draft)).andExpect(status().isForbidden());
        assertEquals(0,calls[0]);
        api.perform(post(analysis).header("X-RiftMind-Cloud","1").header("Host","127.0.0.1:80")
            .header("Origin","http://127.0.0.1:80").contentType("application/json").content(draft))
            .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("先控怒气，再配合嘉文四世。"));
        assertEquals(1,calls[0]);
    }
}
