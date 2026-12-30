package riftmind;

import riftmind.knowledge.RetrievalPipeline;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

public class GuideApiTest {
    private static void verifyServiceBoundaries() {
        var controller=org.springframework.web.bind.annotation.RestController.class;
        for(var type:List.of(Coach.class,ReviewAgent.class,ReviewJobs.class,BackgroundReviews.class,
                ReviewCoach.class,Knowledge.class,DeepSeek.class,BattleCards.class)) {
            assertFalse(type.isAnnotationPresent(controller),type.getName());
            for(var field:type.getDeclaredFields())
                assertFalse(field.getType().isAnnotationPresent(controller),field.toString());
            for(var method:type.getDeclaredMethods()) {
                assertFalse(org.springframework.http.ResponseEntity.class.isAssignableFrom(method.getReturnType()),method.toString());
                for(var parameter:method.getParameterTypes())
                    assertFalse(jakarta.servlet.ServletRequest.class.isAssignableFrom(parameter),method.toString());
            }
        }
    }

    @Test
    public void contract() throws Exception {
        try (var context = new org.springframework.web.context.support.AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new org.springframework.mock.web.MockServletContext());
            context.register(RiftMind.class);
            context.refresh();
            verifyServiceBoundaries();
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            mvc.perform(get("/api/v1/capabilities")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.length()").value(4)).andExpect(jsonPath("$.localCoach").isBoolean())
                .andExpect(jsonPath("$.riot").isBoolean()).andExpect(jsonPath("$.deepseek").isBoolean())
                .andExpect(jsonPath("$.vector").isBoolean());
            mvc.perform(get("/index.html")).andExpect(status().isOk());
            mvc.perform(get("/admin.html")).andExpect(status().isOk());
            if (!System.getenv().getOrDefault("RIFTMIND_DB_URL","").isBlank()) {
                mvc.perform(get("/api/v1/catalog")).andExpect(status().isOk())
                    .andExpect(header().string("X-RiftMind-Source","mysql"))
                    .andExpect(jsonPath("$.heroes").isNotEmpty());
                mvc.perform(get("/api/v1/heroes")).andExpect(status().isOk());
                mvc.perform(get("/api/v1/matchups")).andExpect(status().isOk());
                mvc.perform(get("/api/editor/DrMundo/history")).andExpect(status().isOk());
                return;
            }
            mvc.perform(get("/api/v1/catalog")).andExpect(status().isOk())
               .andExpect(header().string("X-RiftMind-Source","snapshot"))
               .andExpect(jsonPath("$.heroes.length()").value(173))
               .andExpect(jsonPath("$.matches.length()").value(128));
            mvc.perform(get("/api/editor/DrMundo/history")).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/heroes").param("q","鳄鱼").param("lane","1"))
               .andExpect(jsonPath("$[0].id").value("Renekton"));
            mvc.perform(get("/api/v1/heroes").param("detailed","true"))
               .andExpect(jsonPath("$.length()").value(173));
            mvc.perform(get("/api/v1/heroes/DrMundo")).andExpect(jsonPath("$.bans[0].target").value("Aatrox"))
               .andExpect(jsonPath("$.picks[1].ours").value("Gwen"));
            mvc.perform(get("/api/v1/matchups").param("ally","Gwen").param("enemy","DrMundo"))
               .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].steps.length()").value(4));
            mvc.perform(get("/api/v1/matchups").param("ally","Gnar").param("enemy","Camille"))
               .andExpect(jsonPath("$[0].title").value("留跳躲钩索第二段"));
            mvc.perform(get("/api/v1/battle-card").param("ally","Gnar").param("enemy","Camille")
                    .param("jungler","LeeSin"))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.matchup.steps.length()").value(4))
               .andExpect(jsonPath("$.levels.length()").value(3))
               .andExpect(jsonPath("$.gank").value(org.hamcrest.Matchers.containsString("天音波")));
            mvc.perform(get("/api/v1/battle-card").param("ally","Gnar").param("enemy","Irelia"))
               .andExpect(jsonPath("$.threat.target").value("Irelia"))
               .andExpect(jsonPath("$.gank").doesNotExist());
            mvc.perform(get("/api/v1/battle-card").param("ally","Camille").param("enemy","Aatrox"))
               .andExpect(jsonPath("$.matchup").doesNotExist())
               .andExpect(jsonPath("$.opening").isNotEmpty());
            mvc.perform(get("/api/v1/battle-card").param("ally","Gnar").param("enemy","Gnar"))
               .andExpect(status().isBadRequest());
            for (String invalid : java.util.List.of("DrMundo","Gwen","Gnar"))
                mvc.perform(get("/api/v1/battle-card").param("ally","DrMundo").param("enemy","Gwen")
                    .param("jungler",invalid)).andExpect(status().isBadRequest());
            for (var h : Catalog.bundled().heroes()) {
                if (h.roles().contains("2"))
                    mvc.perform(get("/api/v1/battle-card").param("ally","Gnar").param("enemy","Camille")
                        .param("jungler",h.id())).andExpect(status().isOk()).andExpect(jsonPath("$.gank").isNotEmpty());
            }
            mvc.perform(get("/api/v1/knowledge").param("q","纳尔打青钢影6级后"))
               .andExpect(status().isOk()).andExpect(jsonPath("$.hits[0].id").value("Gnar/vs/Camille/2"))
               .andExpect(jsonPath("$.total").value(1979));
            mvc.perform(get("/api/v1/knowledge").param("q","谁克制蒙多"))
               .andExpect(jsonPath("$.hits[0].kind").value("反选"));
            mvc.perform(get("/api/v1/knowledge").param("q","盲僧怎么防抓").param("kind","防抓"))
               .andExpect(jsonPath("$.hits.length()").value(1))
               .andExpect(jsonPath("$.hits[0].id").value("LeeSin/防抓"));
            mvc.perform(get("/api/v1/knowledge").param("q","兰博").param("patch","15.1.1"))
               .andExpect(jsonPath("$.hits").isEmpty()).andExpect(jsonPath("$.mode").value("unavailable"));
            mvc.perform(get("/api/v1/knowledge").param("q","   ")).andExpect(status().isBadRequest());
            var scores = new java.util.HashMap<String,Double>();
            RetrievalPipeline.fuse(scores,java.util.List.of("a","b"));
            RetrievalPipeline.fuse(scores,java.util.List.of("c","b"));
            org.junit.jupiter.api.Assertions.assertTrue(scores.get("b")>scores.get("a"));
            String summary="""
                {"champion":"XinZhao","opponent":"Amumu","role":"JUNGLE","kills":3,"deaths":6,"assists":2,
                 "windowDeaths":2,"enemyObjectives":1,"drop":756,"csChange":-25,"previous":0,"previousEarly":0,"early":true}
                """;
            var reviews=MockMvcBuilders.standaloneSetup(context.getBean(ReviewCoachController.class)).build();
            reviews.perform(post("/api/v1/coach/review").contentType("application/json").content(summary))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.mode").value("规则复盘"))
                .andExpect(jsonPath("$.advice.title").value("多次阵亡止损"))
                .andExpect(jsonPath("$.advice.source.id").value("XinZhao/打法"));
            reviews.perform(post("/api/v1/coach/review").contentType("application/json").content("""
                {"champion":"MissFortune","opponent":"Xayah","role":"BOTTOM","kills":3,"deaths":2,"assists":1,
                 "windowDeaths":0,"enemyObjectives":1,"drop":520,"csChange":-12,"previous":0,"previousEarly":0,"early":false}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.advice.action").value(org.hamcrest.Matchers.containsString("兵线")));
            reviews.perform(post("/api/v1/coach/review").contentType("application/json")
                .content(summary.replace("\"previousEarly\":0","\"previousEarly\":2")))
                .andExpect(status().isBadRequest());
            mvc.perform(post("/api/v1/deepseek").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
            DeepSeekTest.run(context.getBean(CatalogStore.class),context.getBean(Knowledge.class));
            mvc.perform(post("/api/v1/coach/agent").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
            var jobs="/api/v1/coach/agent/jobs";
            mvc.perform(get(jobs+"/mode")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.mode").value(context.getBean(ReviewQueue.class).mode()));
            for(String suffix:List.of("","/read","/cancel")) {
                mvc.perform(post(jobs+suffix).contentType("application/json").content(
                    suffix.isEmpty()?"{}":"{\"id\":null,\"after\":0}")).andExpect(status().isForbidden());
            }
            mvc.perform(post(jobs).contentType("application/json").content("{}")
                .header("Host","127.0.0.1:80").header("Origin","http://127.0.0.1:80")
                .header("X-RiftMind-Cloud","1")).andExpect(status().isBadRequest());
            ReviewJobsTest.run();
            ReviewAgentTest.run(context.getBean(CatalogStore.class),context.getBean(Knowledge.class));
            ReviewDialogueTest.run(context.getBean(CatalogStore.class),context.getBean(Knowledge.class));
            CoachEvaluation.run(context.getBean(CatalogStore.class),context.getBean(Knowledge.class));
            var seed = new Catalog(Catalog.bundled());
            var ctx = Coach.resolve(seed,Knowledge.normalize("纳尔打青钢影，打野盲僧"),null);
            assertEquals(new Coach.Context("Gnar","Camille","LeeSin"),ctx);
            assertEquals(ctx,Coach.resolve(seed,"那六级后呢",ctx));
            assertEquals("Camille",Coach.resolve(seed,"换边",ctx).ally());
            assertEquals(new Coach.Context("DrMundo",null,null),Coach.resolve(seed,"蒙多禁谁",ctx));
            var open = CoachPlan.build("纳尔如何进场",ctx,false,List.of("团战","连招"));
            assertEquals(List.of("团战","连招"),open.steps());
            assertTrue(open.mode().contains("DeepSeek"));
            for (var invalid : List.of(List.of("写入"),List.of("出装","出装"),
                    List.of("连招","打法","符文","出装","加点"))) {
                var fallback = CoachPlan.build("纳尔如何进场",ctx,false,invalid);
                assertEquals(List.of("对线"),fallback.steps());
                assertEquals("规则规划",fallback.mode());
            }
            assertEquals(List.of("打法"),CoachPlan.build("纳尔",new Coach.Context("Gnar",null,null),
                false,List.of("防抓")).steps());
            var solo=new Coach.Context("Gnar",null,null);
            for (var stageContext:List.of(solo,ctx)) {
                for (var question:List.of("纳尔到六之后呢","纳尔有大招之后呢","纳尔六级之后呢"))
                    assertEquals(List.of("对线 · 六级"),CoachPlan.build(question,stageContext,false,List.of()).steps());
                assertEquals(List.of("对线 · 六级","对线 · 三级"),
                    CoachPlan.build("到六和升三",stageContext,false,List.of()).steps());
            }
            assertEquals(List.of("出装"),CoachPlan.build("纳尔出门买什么",solo,false,List.of()).steps());
            assertEquals(List.of("连招"),CoachPlan.build("纳尔有大招怎么连招",solo,false,List.of()).steps());
            var limited = CoachPlan.build("三级和六级出装符文连招",ctx,false,List.of("符文","禁用"));
            assertEquals(List.of("符文","对线 · 三级","对线 · 六级","出装"),limited.steps());
            assertEquals(List.of("连招"),limited.skipped());
            var stub = new CoachModel(null) {
                @Override List<String> plan(String question,List<String> options) {
                    assertTrue(options.contains("对线"));
                    assertFalse(options.contains("防抓"));
                    return List.of("出装","对线");
                }
            };
            var planned = MockMvcBuilders.standaloneSetup(new CoachController(new Coach(context.getBean(CatalogStore.class),
                context.getBean(Knowledge.class),stub))).build();
            planned.perform(post("/api/v1/coach").header("X-RiftMind-Cloud","1")
                .contentType("application/json").content("{\"question\":\"蒙多怕谁\"}")).andExpect(status().isForbidden());
            var phases = planned.perform(post("/api/v1/coach").header("X-RiftMind-Cloud","1")
                .header("Host","127.0.0.1:80").header("Origin","http://127.0.0.1:80").contentType("application/json").content("""
                {"question":"纳尔打青钢影，3级和6级怎么换血？出装呢？"}
                """)).andExpect(request().asyncStarted()).andReturn();
            String stream=planned.perform(asyncDispatch(phases)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(stream.contains("event: plan") && stream.indexOf("event: plan") < stream.indexOf("event: tool"));
            assertTrue(stream.contains("DeepSeek") && stream.indexOf("Gnar/出装") < stream.indexOf("Gnar/vs/Camille/1"));
            assertEquals(3,stream.lines().filter("event: tool"::equals).count());
            for (String id : List.of("Gnar/vs/Camille/1","Gnar/vs/Camille/2","Gnar/出装"))
                assertTrue(stream.contains(id),id);
            assertTrue(stream.contains("event: done"));
            var chat = mvc.perform(post("/api/v1/coach").contentType("application/json").content("""
                {"question":"那六级后呢","context":{"ally":"Gnar","enemy":"Camille","jungle":"LeeSin"}}
                """)).andExpect(request().asyncStarted()).andReturn();
            String events=mvc.perform(asyncDispatch(chat)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/event-stream"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(events.contains("Gnar/vs/Camille/2") && events.contains("event: done"));
            assertTrue(events.contains("event: extract") || events.contains("event: delta"));
            mvc.perform(post("/api/v1/coach").contentType("application/json").content("{\"question\":\" \"}"))
                .andExpect(status().isBadRequest());
            var multi = mvc.perform(post("/api/v1/coach").contentType("application/json").content("""
                {"question":"纳尔打青钢影，敌方打野盲僧，三级怎么打，出装和连招呢？"}
                """)).andExpect(request().asyncStarted()).andReturn();
            String batch=mvc.perform(asyncDispatch(multi)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            for (String id : java.util.List.of("Gnar/vs/Camille/1","LeeSin/防抓","Gnar/出装","Gnar/连招"))
                assertTrue(batch.contains(id),id);
            assertFalse(batch.contains("event: failure"));
            assertTrue(batch.contains("event: trace") && batch.indexOf("event: trace")<batch.indexOf("event: done"));
            mvc.perform(get("/api/v1/coach/metrics")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.requests").value(2))
                .andExpect(jsonPath("$.recent[0].steps.length()").value(4));
            assertEquals(4,batch.lines().filter("event: tool"::equals).count());
            String pool = """
                {"lane":1,"members":[{"id":"Gnar","rank":0},{"id":"Camille","rank":1},
                {"id":"Gwen","rank":1},{"id":"Ahri","rank":0}],"unavailable":[]}
                """;
            mvc.perform(post("/api/v1/draft").contentType("application/json").content(pool))
               .andExpect(status().isOk()).andExpect(jsonPath("$.bans[0].id").value("Jax"))
               .andExpect(jsonPath("$.bans[0].reasons.length()").value(2))
               .andExpect(jsonPath("$.bans[1].id").value("Irelia"));
            mvc.perform(post("/api/v1/draft").contentType("application/json")
                    .content(pool.replace("[]","[\"Jax\"]")))
               .andExpect(jsonPath("$.bans.length()").value(3))
               .andExpect(jsonPath("$.bans[0].id").value("Irelia"));
            mvc.perform(post("/api/v1/draft").contentType("application/json").content("""
                {"lane":1,"members":[{"id":"DrMundo","rank":1},{"id":"Gnar","rank":0}],
                "intended":"DrMundo","unavailable":[]}
                """)).andExpect(jsonPath("$.bans[0].id").value("Aatrox"));
            mvc.perform(post("/api/v1/draft").contentType("application/json").content("""
                {"lane":1,"members":[{"id":"Gnar","rank":0},{"id":"Gwen","rank":1},
                {"id":"DrMundo","rank":0},{"id":"Ahri","rank":0}],"enemy":"DrMundo","unavailable":[]}
                """)).andExpect(jsonPath("$.picks.length()").value(2))
               .andExpect(jsonPath("$.picks[0].id").value("Gwen"))
               .andExpect(jsonPath("$.picks[0].counter.plan").isNotEmpty())
               .andExpect(jsonPath("$.picks[0].matchup").value(true));
            mvc.perform(post("/api/v1/draft").contentType("application/json").content("""
                {"lane":1,"members":[{"id":"Gnar","rank":0},{"id":"Rumble","rank":1}],
                 "enemy":"Irelia","unavailable":[]}
                """)).andExpect(jsonPath("$.picks[0].id").value("Rumble"))
               .andExpect(jsonPath("$.picks[1].threat.why").isNotEmpty());
            DraftBriefTest.run(context.getBean(CatalogStore.class),context.getBean(BattleCards.class),
                context.getBean(Knowledge.class),mvc);
            String lineup = """
                {"lane":0,"members":[{"id":"Camille","rank":0},{"id":"Rumble","rank":0},
                {"id":"Jinx","rank":0},{"id":"Zed","rank":0}],"allies":["Jinx","Zed","JarvanIV"],
                "opponents":["Jax"],"unavailable":[]}
                """;
            mvc.perform(post("/api/v1/draft").contentType("application/json").content(lineup))
               .andExpect(status().isOk()).andExpect(jsonPath("$.picks.length()").value(2))
               .andExpect(jsonPath("$.picks[0].id").value("Rumble"))
               .andExpect(jsonPath("$.picks[0].fit.bonus").value(1))
               .andExpect(jsonPath("$.picks[0].fit.reasons[0]").value("队友偏物理，补充魔法伤害"))
               .andExpect(jsonPath("$.bans").isNotEmpty());
            mvc.perform(post("/api/v1/draft").contentType("application/json").content("""
                {"lane":0,"members":[{"id":"Gragas","rank":0}],"allies":["Jinx","Zed"],
                 "opponents":["Vi"],"enemy":"Jax","unavailable":[]}
                """)).andExpect(jsonPath("$.picks[0].fit.bonus").value(2))
               .andExpect(jsonPath("$.picks[0].fit.reasons.length()").value(4))
               .andExpect(jsonPath("$.bans").isEmpty());
            for (String invalid : java.util.List.of(lineup.replace("Jax","Zed"),
                    lineup.replace("[]","[\"Jinx\"]"), lineup.replace("Jax","Jax\",\"Jax"),
                    lineup.replace("Jax","Jax\",\"Ahri\",\"Gnar\",\"Gwen\",\"Vi")))
                mvc.perform(post("/api/v1/draft").contentType("application/json").content(invalid))
                   .andExpect(status().isBadRequest());
            for (String invalid : java.util.List.of(pool.replace("Gwen","Gnar"),
                    pool.replace("rank\":0","rank\":3"),pool.replace("lane\":1","lane\":9")))
                mvc.perform(post("/api/v1/draft").contentType("application/json").content(invalid))
                   .andExpect(status().isBadRequest());
            mvc.perform(get("/api/v1/heroes/nobody")).andExpect(status().isNotFound());
            mvc.perform(get("/api/v1/heroes").param("lane","6")).andExpect(status().isBadRequest());
        }
    }
    public static void main(String[] args) throws Exception { new GuideApiTest().contract(); }
}
