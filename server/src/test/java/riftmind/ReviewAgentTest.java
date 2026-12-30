package riftmind;

import riftmind.agent.ReviewTools;
import riftmind.review.EventSink;
import riftmind.review.ReviewExecution;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import riftmind.RiotHistory.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

final class ReviewAgentTest {
    private static void execution() throws Exception {
        var metrics=new ReviewMetrics();
        var execution=new ReviewExecution(metrics);
        var query=new ReviewAgent.Query("snapshot","复盘");
        var events=new ArrayList<String>();
        EventSink sink=(type,data)->events.add(type);
        execution.direct(Boolean.TRUE.equals(query.react()),sink,session->{
            execution.direct(Boolean.TRUE.equals(query.react()),sink,other->fail("并发请求应拒绝"));
            Thread.currentThread().interrupt();
            try {
                assertThrows(InterruptedIOException.class,()->execution.queued(Boolean.TRUE.equals(query.react()),sink,other->fail()));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally { Thread.interrupted(); }
            assertTrue(session.model("规划工具",()->new DeepSeek.Answer("",0,0,false,"繁忙")).isEmpty());
        });
        assertEquals(List.of("trace","error","error"),events);
        assertEquals(1,metrics.snapshot().requests());
        assertEquals(1,metrics.snapshot().missing());
        assertFalse(metrics.snapshot().recent().get(0).steps().get(0).ok());

        events.clear();
        var cancelledEvents=new ArrayList<String>();
        var cancelled=new EventSink() {
            public boolean interrupted() { return cancelledEvents.contains("step"); }
            public void emit(String type,Object data) { cancelledEvents.add(type); }
        };
        assertThrows(InterruptedIOException.class,()->execution.queued(Boolean.TRUE.equals(query.react()),cancelled,session->{
            session.emit("step","准备调用");
            session.model("规划工具",()->fail("已取消的请求不能调用模型"));
        }));
        assertEquals(List.of("trace","step"),cancelledEvents);
        assertEquals(1,metrics.snapshot().interrupted());
        assertEquals(1,metrics.snapshot().models());

        execution.direct(Boolean.TRUE.equals(query.react()),sink,session->{ throw new IllegalStateException("private"); });
        execution.queued(Boolean.TRUE.equals(query.react()),sink,session->session.complete("完成"));
        assertEquals(List.of("trace","error","trace","done"),events);
        assertEquals(4,metrics.snapshot().requests());
        assertEquals(1,metrics.snapshot().completed());
    }

    private static void archive() throws Exception {
        var path=java.nio.file.Files.createTempFile("review-test-", ".sqlite");
        try {
            var metrics=new ReviewMetrics(path.toString());
            for(int i=0;i<105;i++) {
                var run=metrics.start(true);
                if(i>=85) run.outcome="完成";
                run.steps.add(new ReviewMetrics.Step("选择",12,true,true,10,2));
                run.finish();
            }
            for(int i=0;i<21;i++) metrics.evaluate();
            var stored=metrics.snapshot();
            assertEquals("sqlite",stored.storage());
            assertEquals(100,stored.requests());
            assertEquals(20,stored.latest().completed());
            assertEquals(20,stored.prior().requests());
            assertEquals(0,stored.prior().completed());
            assertEquals(1000,stored.input());
            assertEquals(20,stored.evaluations().size());
            assertEquals(stored,new ReviewMetrics(path.toString()).snapshot());
            try(var db=java.sql.DriverManager.getConnection("jdbc:sqlite:"+path); var s=db.createStatement();
                var rows=s.executeQuery("SELECT COUNT(*) FROM review_log")) {
                assertTrue(rows.next());
                assertEquals(120,rows.getInt(1));
            }
            var fallback=new ReviewMetrics(path.resolve("missing.sqlite").toString());
            fallback.start(false).finish();
            assertEquals("unavailable",fallback.snapshot().storage());
            assertEquals(1,fallback.snapshot().requests());
        } finally { java.nio.file.Files.deleteIfExists(path); }
    }

    static Game game(String id,String champion,boolean win) {
        return new Game(id,100,1500,420,champion,"","JUNGLE",win,2,1,3,180,1,6,11,Map.of());
    }
    static void run(CatalogStore store,Knowledge knowledge) throws Exception {
        assertTrue(ReviewTools.parsePlan("{\"tools\":[\"时间线\",\"写入\"]}").isEmpty());
        assertEquals(List.of("时间线"),ReviewTools.parsePlan("{\"tools\":[\"时间线\",\"时间线\"]}"));
        archive();
        execution();
        var suite=ReviewEvaluation.checks();
        assertEquals(12,suite.size());
        for (var check:suite) assertTrue(check.passed(),check.name());
        var window=new ReviewMetrics();
        for (int i=0;i<101;i++) window.start(false).finish();
        assertEquals(100,window.snapshot().requests());
        assertEquals(10,window.snapshot().recent().size());
        regression(store,knowledge);
        retrieval(store,knowledge);
        TrainingEvaluation.run(store,knowledge);
        var reads=new AtomicInteger();
        var riot=new RiotHistory((RiotClient.Transport)null) {
            @Override List<Game> snapshot(String key) {
                return "secret".equals(key)?List.of(game("JP1_1","Gnar",true),game("JP1_2","XinZhao",false),
                    game("JP1_3","XinZhao",false),game("JP1_4","XinZhao",false)):null;
            }
            @Override public MatchReview review(ReviewQuery q) {
                reads.incrementAndGet();
                assertTrue(List.of("JP1_2","JP1_3","JP1_4").contains(q.id()));
                if (q.id().equals("JP1_3")) throw new RiotClient.Failure(404,"not found");
                return new MatchReview(
                    List.of(new MatchReview.Point(600,3000,60,50,-350,null)),List.of(331),List.of());
            }
        };
        var selectionEvents=new ArrayList<String>();
        var rejected=ReviewSelection.select(new ReviewAgent.Query("secret","纳尔为什么输"),
            riot,store,(type,data)->selectionEvents.add(type));
        assertTrue(rejected.isEmpty());
        assertEquals(List.of("step","facts","error"),selectionEvents);
        assertEquals(0,reads.get());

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
        new ReviewAgent(riot,store,knowledge,cloud).run(new ReviewAgent.Query("secret","纳尔为什么输"),new Sse(out));
        agent.run(new ReviewAgent.Query("expired","为什么输"),new Sse(out));
        agent.run(new ReviewAgent.Query("secret","兰博怎么输的"),new Sse(out));
        assertEquals(0,calls.get());
        out.reset();
        agent.run(new ReviewAgent.Query("secret","我最近玩赵信为什么输？"),new Sse(out));
        String events=out.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(2,calls.get(),events);
        assertEquals(3,reads.get());
        assertTrue(events.contains("负局时间线 2/3 场") && events.contains("目标 0 次"));
        assertTrue(events.contains("谁先动手") && events.contains("少打多先手次数"));
        assertTrue(events.contains("event: done") && events.contains("第2场") && events.contains("[45,15]"));
        assertFalse(events.contains("JP1_") || events.contains("secret"));
        var stats=agent.metrics();
        assertEquals(3,stats.requests());
        assertEquals(1,stats.completed());
        assertEquals(1,stats.fallbacks());
        assertEquals(3,stats.tools());
        assertEquals(2,stats.models());
        assertEquals(90,stats.input());
        assertEquals(30,stats.output());
        assertEquals(0,stats.missing());
        var payload=MockMvcBuilders.standaloneSetup(new ReviewAgentController(agent)).build()
            .perform(get("/api/v1/coach/agent/metrics")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(payload.contains("训练规划") && payload.contains("checks"));
        assertFalse(payload.contains("secret") || payload.contains("JP1_") || payload.contains("赵信"));
        try {
            assertThrows(IOException.class,()->agent.run(new ReviewAgent.Query("expired","问题"),new Sse(new OutputStream(){
                public void write(int b) throws IOException { throw new IOException(); }
            })));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(1,agent.metrics().interrupted());
        } finally {
            Thread.interrupted(); // This test reuses the same thread for the next request.
        }
        out.reset();
        agent.run(new ReviewAgent.Query("secret","我最近为什么输？下一场优先练什么？"),new Sse(out));
        assertTrue(out.toString().contains("回退"));
        assertEquals(3,reads.get());
        progressive(store,knowledge,riot,reads);
        lossCoverage(store,knowledge);
    }

    private static void lossCoverage(CatalogStore store,Knowledge knowledge) throws Exception {
        assertFalse(ReviewSelection.lossQuestion("我为什么输出这么低"));
        assertFalse(ReviewSelection.lossQuestion("胜负对比，负局有何区别"));
        var reads=new ArrayList<String>();
        var riot=new RiotHistory((RiotClient.Transport)null) {
            @Override List<Game> snapshot(String key) {
                return List.of(sample("1",true,1),sample("2",false,1),sample("3",true,1),
                    sample("4",false,1),sample("5",true,1));
            }
            @Override public MatchReview review(ReviewQuery q) {
                reads.add(q.id());
                return new MatchReview(List.of(),List.of(331),List.of());
            }
        };
        var mapper=tools.jackson.databind.json.JsonMapper.builder().build();
        var calls=new AtomicInteger();
        var model=new DeepSeek(store,knowledge,body->{
            String response=calls.incrementAndGet()==1?"{\"tools\":[\"胜负对比\"]}":"{\"choice\":1}";
            return new DeepSeek.Reply(200,mapper.writeValueAsString(
                Map.of("choices",List.of(Map.of("message",Map.of("content",response))))));
        });
        var reports=new ArrayList<ReviewAgent.Report>();
        new ReviewAgent(riot,store,knowledge,model).run(new ReviewAgent.Query("secret","我为什么输"),
            (type,data)->{if ("report".equals(type)) reports.add((ReviewAgent.Report)data);});
        assertEquals(List.of("2","4"),reads);
        assertEquals(2,calls.get());
        assertTrue(reports.get(0).coverage().contains("负局时间线 2/2 场"));
        assertEquals(List.of(2,4),reports.get(0).checks().stream().map(TacticalReview.Check::number).toList());
    }

    private static void progressive(CatalogStore store,Knowledge knowledge,RiotHistory riot,AtomicInteger reads) throws Exception {
        var json=tools.jackson.databind.json.JsonMapper.builder().build();
        var allowed=List.of("时间线");
        for (var raw:List.of("""
            {"action":"时间线","id":"JP1_1"}""","""
            {"action":"写入","action":"时间线"}""","""
            {"action":"时间线"} {}""","""
            {"action":"结束"}"""))
            assertEquals("",ReviewTools.decision(raw,allowed));
        var queue=new ArrayDeque<String>();
        var requests=new ArrayList<String>();
        var model=new DeepSeek(store,knowledge,body->{
            assertFalse(body.contains("secret") || body.contains("JP1_"));
            requests.add(body);
            assertFalse(queue.isEmpty(),"超出调用预算");
            String next=queue.remove();
            String content=json.writeValueAsString(switch(next) {
                case "练习" -> Map.of("choice",1);
                case "第二项" -> Map.of("choice",2);
                default -> Map.of("action",next);
            });
            return new DeepSeek.Reply(200,json.writeValueAsString(Map.of("choices",
                List.of(Map.of("message",Map.of("content",content))))));
        });
        var agent=new ReviewAgent(riot,store,knowledge,model);
        var out=new ByteArrayOutputStream();
        var query=new ReviewAgent.Query("secret","赵信经济差怎么改善",null,true);
        reads.set(0);
        queue.addAll(List.of("胜负对比","第二项"));
        var mvc=MockMvcBuilders.standaloneSetup(new ReviewAgentController(agent)).build();
        var pending=mvc.perform(post("/api/v1/coach/agent").contentType("application/json")
            .with(req->{req.setLocalPort(8098); return req;})
            .header("Host","127.0.0.1:8098").header("Origin","http://127.0.0.1:8098")
            .header("X-RiftMind-Cloud","1").content(json.writeValueAsString(query)))
            .andExpect(request().asyncStarted()).andReturn();
        var response=mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith("text/event-stream")).andReturn().getResponse();
        String stream=response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(2,agent.metrics().missing());
        assertEquals("ReAct",agent.metrics().recent().get(0).mode());
        assertEquals(2,stream.lines().filter("event: usage"::equals).count(),stream);
        assertFalse(stream.contains("secret") || stream.contains("JP1_"));
        var progress=Arrays.stream(stream.split("\n\n")).filter(e->e.startsWith("event: agent\n"))
            .map(e->json.readValue(e.split("data: ",2)[1],ReviewAgent.Progress.class)).toList();
        assertEquals(List.of("战绩分析","时间线核对","战术分析","训练规划"),
            progress.stream().map(ReviewAgent.Progress::role).toList());
        assertTrue(progress.get(1).detail().contains("1 / 2"));
        assertTrue(progress.get(3).detail().contains("第3场"));
        assertTrue(stream.contains("event: citation\ndata: 3\n"));
        assertTrue(stream.contains("event: done\ndata: \"第3场"));
        assertEquals(2,requests.size(),stream);
        assertTrue(stream.contains("跳过本轮模型决策") && stream.contains("执行 · 交叉核对"));
        assertTrue(requests.get(0).contains("剩余决策次数") && requests.get(0).contains("待核对"));
        assertTrue(requests.get(1).contains("胜局无样本"));
        assertTrue(requests.get(1).contains("5:31") && requests.get(1).contains("时间线不可用"));
        assertTrue(requests.get(1).contains("候选练习") && requests.get(1).contains("补刀差缺测"));
        assertTrue(stream.contains("event: citation") && stream.contains("event: done"));
        assertEquals(2,reads.get());
        out.reset();
        queue.addAll(List.of("时间线","时间线","练习"));
        agent.run(query,new Sse(out));
        assertEquals(4,reads.get());
        assertTrue(queue.isEmpty() && out.toString().contains("保留已有证据"));
        out.reset();
        queue.addAll(List.of("英雄攻略","练习"));
        agent.run(query,new Sse(out));
        assertTrue(queue.isEmpty() && out.toString().contains("回退") && !out.toString().contains("event: card"));
        out.reset();
        queue.addAll(List.of("胜负对比","结束","练习"));
        agent.run(new ReviewAgent.Query("secret","赵信胜负对比",null,true),new Sse(out));
        assertTrue(queue.isEmpty() && out.toString().contains("结束取证") && out.toString().contains("event: done"));
        assertTrue(out.toString().contains("本次未调度") && out.toString().contains("无攻略引用"));
        assertFalse(out.toString().contains("event: citation") || out.toString().contains("event: card"));
        assertEquals(6,reads.get());
        out.reset();
        int offset=requests.size();
        queue.addAll(List.of("时间线","英雄攻略","练习"));
        agent.run(new ReviewAgent.Query("secret","赵信补刀为什么落后",null,true),new Sse(out));
        assertTrue(queue.isEmpty() && requests.get(offset+1).contains("补刀差缺测"));
        assertEquals(8,reads.get());
        out.reset();
        int full=requests.size();
        queue.addAll(List.of("时间线","胜负对比","结束","练习"));
        agent.run(new ReviewAgent.Query("secret","赵信胜负对比",null,true),new Sse(out));
        assertEquals(full+4,requests.size());
        assertTrue(queue.isEmpty() && out.toString().contains("结束取证"));
        assertEquals(10,reads.get());
        out.reset();
        var local=new LocalReviewQueue(agent::queued);
        var jobs=new ReviewJobs(local,180_000);
        try {
            int before=requests.size();
            queue.addAll(List.of("胜负对比","第二项"));
            var task=new ReviewJobs.Submit(UUID.randomUUID(),query);
            jobs.enqueue(task);
            var page=ReviewJobsTest.await(jobs,task,"done");
            assertEquals(2,page.events().stream().filter(e->e.type().equals("usage")).count());
            assertEquals(page,jobs.enqueue(task));
            var last=jobs.read(new ReviewJobs.Cursor(task.id(),page.next()-1),false);
            assertEquals("done",last.events().get(0).type());
            assertEquals(before+2,requests.size());
            assertTrue(queue.isEmpty());
        } finally { local.close(); }
        var failed=new DeepSeek(store,knowledge,body->new DeepSeek.Reply(429,""));
        var selection=new ReviewTeam.Training(failed).ask(new ReviewTeam.TrainingTask(
            "怎么练",List.of(),new ReviewAgent.Report("",List.of(),"","",List.of()),List.of(),null,""));
        assertFalse(selection.error().isEmpty());
    }

    private static Game sample(String id,boolean win,int deaths) {
        return new Game(id,100,1500,400,"XinZhao","","JUNGLE",win,2,deaths,3,180,1,6,11,Map.of());
    }

    static void regression(CatalogStore store,Knowledge knowledge) throws Exception {
        var g=new Game("JP1_8",100,1500,420,"Gnar","","TOP",true,2,1,3,180,1,6,11,
            Map.of(1,new Pick("Gnar",100),6,new Pick("Camille",200)));
        var evidence=new MatchReview(List.of(new MatchReview.Point(600,3000,60,0,100,-8)),List.of(600),List.of(
            new MatchReview.Event(660,"DRAGON",1,0,List.of(),null,null),
            new MatchReview.Event(915,"RIFTHERALD",6,200,List.of(),null,null),
            new MatchReview.Event(990,"HORDE",0,0,List.of(),null,null)));
        assertEquals(new ReviewAgent.Observation(false,100,0,-8,2,1,true),ReviewEvidence.observe(g,evidence));
        assertTrue(new ReviewMemory.Training("Gnar","TOP","cs",-8,3,0).valid());
        assertTrue(new ReviewMemory.Training("Gnar","TOP","ready",1,3,3).valid());
        assertFalse(new ReviewMemory.Training("Gnar","TOP","kp",101,3,100).valid());
        assertFalse(new ReviewMemory.Training("Gnar","UTILITY","cs",-8,3,0).valid());
        var win=sample("JP1_2",true,0);
        var loss=sample("JP1_3",false,6);
        var other=sample("JP1_4",true,3);
        assertEquals(List.of(loss,win),ReviewSelection.focus(List.of(loss,sample("JP1_5",false,4),win),true));
        for (var invalid:List.of("仅第3场有记录","{\"choice\":-1}","{\"choice\":3}","{\"choice\":1.2}","{\"choice\":\"1\"}"))
            assertEquals(0,ReviewTraining.choice(invalid,2));
        var riot=new RiotHistory((RiotClient.Transport)null) {
            @Override List<Game> snapshot(String key) {
                return List.of(game("JP1_1","LeeSin",false),win,loss,other);
            }
            @Override public MatchReview review(ReviewQuery q) {
                boolean won=q.id().equals(win.id());
                if (!won) assertEquals(loss.id(),q.id());
                return new MatchReview(
                    List.of(new MatchReview.Point(600,3000,60,50,won?411:-390,null)),
                    won?List.of():List.of(331,683,785,921,1025,1096),List.of());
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
        new ReviewAgent(riot,store,knowledge,cloud).run(new ReviewAgent.Query("secret","赵信胜负对比"),new Sse(out));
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
        assertEquals(new ReviewAgent.Observation(false,411,0,null,0,0,false),report.rows().get(0).sample());
        assertEquals(new ReviewAgent.Observation(true,-390,0,null,0,0,false),report.rows().get(1).sample());
        assertNull(report.rows().get(2).sample());
        assertNull(ReviewEvidence.observe(loss,new MatchReview(
            List.of(new MatchReview.Point(600,3000,60,50,-390,null)),List.of(),List.of())));
        assertNull(ReviewEvidence.observe(win,new MatchReview(List.of(),List.of(),List.of())));
        var agent=new ReviewAgent(riot,store,knowledge,cloud);
        for (var invalid:List.of(new ReviewAgent.Memory("Gnar","TOP",3,2,3,-100),
                new ReviewAgent.Memory("XinZhao","TOP",3,2,3,-100),
                new ReviewAgent.Memory("XinZhao","JUNGLE",3,4,3,-100),
                new ReviewAgent.Memory("XinZhao","JUNGLE",3,1,0,100))) {
            out.reset();
            agent.run(new ReviewAgent.Query("secret","赵信",invalid),new Sse(out));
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
            new ReviewAgent.Memory("XinZhao","JUNGLE",3,2,3,-100)),new Sse(out));
        assertTrue(out.toString().contains("已召回") && out.toString().contains("每次过河前"));
        assertTrue(out.toString().contains("胜局 2 场，场均阵亡 1.5 次"));
        var windows=new ReviewMemory.Windows(2,0,-180,20,2);
        var past=new ReviewAgent.Memory("XinZhao","JUNGLE",6,2,6,-80,windows);
        assertTrue(past.valid() && past.frequentEarly());
        assertFalse(new ReviewAgent.Memory("XinZhao","JUNGLE",6,1,6,-80,windows).valid());
        assertFalse(new ReviewAgent.Memory("XinZhao","JUNGLE",6,2,4,-80,windows).valid());
        var training=new ReviewMemory.Training("XinZhao","JUNGLE","gold",-200,3,80);
        var previous=new ReviewMemory.Previous(3,"团战");
        var requests=new AtomicInteger();
        var linked=new ReviewAgent(riot,store,knowledge,new DeepSeek(store,knowledge,body->{
            assertTrue(body.contains("再前三场") && body.contains("训练后 80 金") && body.contains("第3场 · 团战"));
            assertFalse(body.contains("JP1_") || body.contains("secret") || body.contains("第2场"));
            String reply=requests.incrementAndGet()==1?"{\"tools\":[\"时间线\"]}":"{\"choice\":1}";
            return new DeepSeek.Reply(200,tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(
                Map.of("choices",List.of(Map.of("message",Map.of("content",reply))))));
        }));
        for (var bad:List.of(
                new ReviewAgent.Query("secret","赵信",past,false,training,new ReviewMemory.Previous(1,"团战")),
                new ReviewAgent.Query("secret","赵信",past,false,training,new ReviewMemory.Previous(3,"任意指令")),
                new ReviewAgent.Query("secret","赵信",past,false,training,new ReviewMemory.Previous(99,"团战")),
                new ReviewAgent.Query("secret","赵信",past,false,new ReviewMemory.Training("XinZhao","TOP","safe",1,3,2),previous),
                new ReviewAgent.Query("secret","赵信",past,false,new ReviewMemory.Training("XinZhao","JUNGLE","safe",1,2,2),previous))) {
            out.reset();
            linked.run(bad,new Sse(out));
            assertTrue(out.toString().contains("未调用云端"));
        }
        assertEquals(0,requests.get());
        out.reset();
        var mapper=tools.jackson.databind.json.JsonMapper.builder().build();
        var query=new ReviewAgent.Query("secret","请结合这场的时间线和上次练习方向，给我下局能验证的练习。",past,false,training,previous);
        linked.run(mapper.readValue(mapper.writeValueAsString(query),ReviewAgent.Query.class),new Sse(out));
        assertEquals(2,requests.get(),out.toString());
        assertTrue(out.toString().contains("XinZhao/团战") && out.toString().contains("对照训练前均值 -200 金"));
        assertTrue(out.toString().contains("对比两次进场"));
        assertFalse(out.toString().contains("第2场"));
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
