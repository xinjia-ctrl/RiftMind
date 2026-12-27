package riftmind;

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
        mvc.perform(post(url).contentType("application/json").content(draft))
            .andExpect(status().isOk()).andExpect(jsonPath("$.ours.length()").value(5))
            .andExpect(jsonPath("$.theirs.length()").value(4))
            .andExpect(jsonPath("$.jungle").value("蔚（推测）"))
            .andExpect(jsonPath("$.card.gank").value(containsString("蓄拳")))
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
