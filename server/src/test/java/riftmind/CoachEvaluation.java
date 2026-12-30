package riftmind;

import riftmind.knowledge.Doc;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** 固定样本只检验规划、证据与输出契约，不评判游戏策略。 */
final class CoachEvaluation {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private record Case(String question,Coach.Context context,List<String> tools,List<String> ids) {}
    private static Case one(String q,String tool,String id) {
        return new Case(q,null,List.of(tool),List.of(id));
    }
    static void run(CatalogStore store,Knowledge knowledge) throws Exception {
        CoachOrderTest.run(store,knowledge);
        var offline=new CoachModel(null);
        var coach=new Coach(store,knowledge,offline);
        var context=new Coach.Context("Gnar","Camille","LeeSin");
        var cases=List.of(
            one("纳尔打青钢影抢六怎么打","对线 · 六级","Gnar/vs/Camille/2"),
            new Case("那什么时候该退",context,List.of("对线 · 撤退"),List.of("Gnar/vs/Camille/3")),
            new Case("先说抢六再说抢三",context,List.of("对线 · 六级","对线 · 三级"),
                List.of("Gnar/vs/Camille/2","Gnar/vs/Camille/1")),
            one("纳尔打青钢影6级后","对线 · 六级","Gnar/vs/Camille/2"),
            one("青钢影打纳尔撤退","对线 · 撤退","Camille/vs/Gnar/3"),
            one("剑魔打蒙多三级","对线 · 三级","Aatrox/vs/DrMundo/1"),
            one("蒙多建议ban谁","禁用","DrMundo/ban/"),
            one("谁克制蒙多","反选","DrMundo/pick/"),
            one("盲僧怎么防抓","防抓","LeeSin/防抓"),
            one("兰博团战","团战","Rumble/团战"),
            one("纳尔怎么接技能","连招","Gnar/连招"),
            one("阿狸出装","出装","Ahri/出装"),
            one("青钢影符文","符文","Camille/符文"),
            one("赵信怎么玩","打法","XinZhao/打法"),
            one("兰博主什么","加点","Rumble/加点"),
            new Case("换边看开局",context,List.of("对线 · 开局"),List.of("Camille/vs/Gnar/0")),
            new Case("那六级后呢",context,List.of("对线 · 六级"),List.of("Gnar/vs/Camille/2")),
            new Case("纳尔打青钢影，三级和六级，出装呢",null,
                List.of("对线 · 三级","对线 · 六级","出装"),List.of("Gnar/vs/Camille/1","Gnar/vs/Camille/2","Gnar/出装")),
            new Case("纳尔打青钢影，打野盲僧，三级和连招",null,
                List.of("对线 · 三级","防抓","连招"),List.of("Gnar/vs/Camille/1","LeeSin/防抓","Gnar/连招"))
        );
        int routes=0,hits=0,total=0,grounded=0;
        var errors=new ArrayList<String>();
        for (var item:cases) {
            var out=new ByteArrayOutputStream();
            coach.ask(new Coach.Question(item.question(),item.context()),true).publish(new Sse(out));
            var tools=new ArrayList<String>();
            List<Doc> sources=List.of();
            int answers=0;
            String stream=out.toString(StandardCharsets.UTF_8);
            boolean done=false;
            int traces=0;
            String prefix=item.question()+" · ";
            for (var event:stream.split("\n\n")) {
                var parts=event.split("\ndata: ",2);
                switch(parts[0]) {
                    case "event: done" -> done="true".equals(parts[1].strip());
                    case "event: failure" -> errors.add(prefix+"服务失败");
                    case "event: trace" -> {
                        traces++;
                        var trace=JSON.readTree(parts[1]);
                        if (!"已回答".equals(trace.path("outcome").asString()))
                            errors.add(prefix+"未完整回答 "+trace.path("outcome"));
                        if (trace.path("steps").size()!=tools.size())
                            errors.add(prefix+"追踪步骤数与工具调用数不同");
                    }
                    case "event: tool" -> { tools.add(JSON.readValue(parts[1],String.class)); sources=List.of(); }
                    case "event: sources" -> sources=List.of(JSON.readValue(parts[1],Doc[].class));
                    case "event: extract" -> {
                        if (tools.size()!=answers+1 || answers>=item.ids().size()) {
                            errors.add(prefix+"提取事件与工具步骤不匹配 "+(answers+1));
                            continue;
                        }
                        var text=JSON.readValue(parts[1],String.class);
                        var originals=sources.stream().map(d->d.title()+"\n"+d.text()).toList();
                        boolean list=Set.of("禁用","反选").contains(tools.get(tools.size()-1));
                        if (list ? text.equals(String.join("\n\n",originals)) : originals.contains(text)) grounded++;
                        else errors.add(prefix+"原文不一致，步骤 "+(answers+1));
                        var target=item.ids().get(answers++);
                        if (!sources.isEmpty() && (target.endsWith("/") ? sources.get(0).id().startsWith(target)
                            : sources.get(0).id().equals(target))) hits++;
                        else errors.add(prefix+(sources.isEmpty()?"未召回":"首条证据偏离")+" 预期 "+target+
                            " 实际 "+sources.stream().map(Doc::id).limit(3).toList());
                    }
                }
            }
            if (tools.equals(item.tools())) routes++;
            else errors.add(prefix+"路由 预期 "+item.tools()+" 实际 "+tools);
            if (!done || traces!=1) errors.add(prefix+"流未正常结束或追踪记录数异常");
            if (answers!=item.ids().size()) errors.add(prefix+"回答数量 "+answers+"/"+item.ids().size());
            total+=item.ids().size();
        }
        System.out.printf("教练固定集 · 规则规划 %d/%d · 首条证据匹配 %d/%d · 原文一致 %d/%d%n",
            routes,cases.size(),hits,total,grounded,total);
        assertTrue(errors.isEmpty(),()->String.join("\n",errors));
        assertEquals(cases.size(),routes);
        assertEquals(total,hits);
        assertEquals(total,grounded);
        var stats=coach.metrics();
        assertEquals(total,stats.lookups());
        assertEquals(total,stats.hits());
        assertEquals(0,stats.fallbacks());
        assertEquals(10,stats.recent().size());
        assertFalse(JSON.writeValueAsString(stats).contains("纳尔"));
        var stub=new CoachModel(null) {
            @Override boolean enabled() { return true; }
        };
        var fallback=new Coach(store,knowledge,stub);
        fallback.ask(new Coach.Question("纳尔出装",null),true).publish(new Sse(OutputStream.nullOutputStream()));
        assertEquals(1,fallback.metrics().fallbacks());
        assertThrows(IOException.class,()->coach.ask(new Coach.Question("纳尔出装",null),true)
            .publish((type,data)->{throw new IOException();}));
        assertEquals(1,coach.metrics().interrupted());
        var calls=new int[1];
        var simulated=new CoachModel(new DeepSeek(store,knowledge,body->{
            calls[0]++;
            String result=body.contains("问题=蒙多有哪些天敌") ? "[\"禁用·列举\"]" :
                body.contains("出装") && body.contains("问题=纳尔出装") ? "[\"出装\"]" : "[]";
            return new DeepSeek.Reply(200,JSON.writeValueAsString(Map.of("choices",
                List.of(Map.of("message",Map.of("content",result))))));
        }));
        var mixed=new Coach(store,knowledge,simulated);
        for (String question:List.of("纳尔出装","纳尔打阿木木三级","实时胜率"))
            mixed.ask(new Coach.Question(question,null),true).publish(new Sse(OutputStream.nullOutputStream()));
        var snapshot=mixed.metrics();
        assertEquals(2,snapshot.lookups());
        assertEquals(1,snapshot.hits());
        assertEquals(1,snapshot.answered());
        assertEquals(1,snapshot.modelAnswers());
        assertEquals(1,snapshot.fallbacks());
        assertEquals(2,calls[0]);
        mixed.ask(new Coach.Question("蒙多有哪些天敌",null),false).publish(new Sse(OutputStream.nullOutputStream()));
        assertEquals(2,calls[0]);
        String enemies=answerText(mixed,"蒙多有哪些天敌");
        assertTrue(enemies.contains("格温") && enemies.contains("剑魔"),enemies);
        assertEquals(3,calls[0]);
        for (var service:List.of(coach,mixed)) {
            var answer=answerText(service,"蒙多怕谁？");
            assertTrue(answer.contains("格温") && answer.contains("剑魔"),answer);
            assertTrue(answer.contains("\n\n"),answer);
            assertFalse(answerText(service,"蒙多最怕谁？").contains("\n\n"));
        }
        compareTopics(coach);
        checkSynthesis(store,knowledge);
        checkOpponentSwitch(coach);
        var wrongPick=new CoachModel(null) {
            @Override List<String> plan(String prompt,List<String> options) {
                return prompt.contains("换成剑魔") ? List.of("敌方·亚托克斯","反选·列举") : List.of();
            }
        };
        checkOpponentSwitch(new Coach(store,knowledge,wrongPick));
        var opponent=new Coach.Context(null,"DrMundo",null);
        assertEquals(opponent,Coach.resolve(store.current(),"对面选蒙多",null));
        for (String q:List.of("对面选蒙多","对面锁了蒙多我拿什么","对方拿了蒙多","谁克制蒙多")) {
            for (var prior:Arrays.asList(null,new Coach.Context("Gnar",null,null))) {
                var picks=answerText(coach,q,prior);
                assertTrue(picks.contains("反选格温") && picks.contains("剑魔"),picks);
            }
        }
        var single=answerText(coach,"那只能选一个呢",opponent);
        assertTrue(single.contains("反选") && !single.contains("\n\n"));
        var roleModel=new CoachModel(new DeepSeek(store,knowledge,body->{
            var labels=body.contains("问题=他们亮了蒙多")
                ? List.of("敌方·蒙多","反选·列举") : List.of("我方·蒙多","敌方·蒙多","反选·单选");
            return new DeepSeek.Reply(200,JSON.writeValueAsString(Map.of("choices",
                List.of(Map.of("message",Map.of("content",JSON.writeValueAsString(labels)))))));
        }));
        var roleCoach=new Coach(store,knowledge,roleModel);
        var stream=new ByteArrayOutputStream();
        roleCoach.ask(new Coach.Question("他们亮了蒙多",null),true).publish(new Sse(stream));
        var events=stream.toString(StandardCharsets.UTF_8);
        assertTrue(events.contains(JSON.writeValueAsString(opponent)) && events.contains("DeepSeek +"),events);
        assertTrue(answerText(roleCoach,"对面选蒙多").contains("\n\n"));
        assertEquals(List.of("对线"),CoachPlan.build("我玩纳尔对面选蒙多怎么打",
            new Coach.Context("Gnar","DrMundo",null),false,List.of()).steps());
        assertTrue(answerText(coach,"我玩格温对面选蒙多怎么打").contains("格温打蒙多"));
        assertTrue(answerText(coach,"对面选蒙多我玩格温怎么打").contains("格温打蒙多"));
        var mundo=new Coach.Context("DrMundo",null,null);
        var c=store.current();
        var follow=Coach.resolve(c,"我为什么怕格温",mundo);
        assertEquals(new Coach.Context("DrMundo","Gwen",null),follow);
        assertNull(Coach.resolve(c,"我为什么怕格温",null).ally());
        var why=answerText(coach,"我为什么怕格温",mundo);
        assertTrue(why.contains("格温") && why.contains("最大生命值") && !why.contains("剑魔"),why);
        assertFalse(answerText(coach,"那只能禁一个呢",mundo).contains("\n\n"));
        var compare=answerText(coach,"蒙多打格温和剑魔谁更难打",null);
        assertTrue(compare.contains("格温") && compare.contains("剑魔"),compare);
        var semantic=new CoachModel(null) {
            @Override List<String> plan(String prompt,List<String> options) {
                assertTrue(prompt.contains("本轮提及") && options.contains("禁用·单选"));
                return List.of("禁用·单选");
            }
        };
        var parsed=CoachQuery.understand(c,mundo,"这个位置我该把谁送上去",false,semantic);
        assertEquals(List.of("禁用"),parsed.plan().steps());
        var rewritten=CoachQuery.rewrite(c,mundo,parsed,"这个位置我该把谁送上去","禁用","");
        assertEquals(CoachQuery.Format.SINGLE,rewritten.format());
        assertEquals("蒙多优先禁用谁",rewritten.rewritten());
        for (var malformed:List.of(List.of("删除"),List.of("禁用·列举","禁用·单选"),List.of("禁用·解释"))) {
            var invalid=new CoachModel(null) {
                @Override List<String> plan(String prompt,List<String> options) { return malformed; }
            };
            var fallbackPlan=CoachQuery.understand(c,mundo,"蒙多怕谁",false,invalid);
            assertEquals("规则规划",fallbackPlan.plan().mode());
            assertEquals(List.of("禁用"),fallbackPlan.plan().steps());
        }
        var unavailable=new CoachModel(null) {
            @Override List<String> plan(String prompt,List<String> options) throws IOException { throw new IOException(); }
        };
        assertTrue(answerText(new Coach(store,knowledge,unavailable),"蒙多怕谁").contains("剑魔"));
        var window=new CoachMetrics();
        for (int i=0;i<=100;i++) window.record(new CoachMetrics.Trace("t"+i,"仅提示",i,0,"规则",List.of()));
        assertEquals(100,window.snapshot().requests());
        assertEquals(95,window.snapshot().p95Ms());
    }

    private static void checkSynthesis(CatalogStore store,Knowledge knowledge) throws IOException {
        var semantic=new CoachModel(null) {
            @Override boolean enabled() { return true; }
            @Override List<String> plan(String q,List<String> options) {
                return List.of(q.contains("五人")?"对比·团战":"禁用");
            }
        };
        var semanticCoach=new Coach(store,knowledge,semantic);
        assertTrue(turn(semanticCoach,"纳尔和兰博谁更适合五人交锋",null).contains("Rumble/团战"));
        assertTrue(turn(semanticCoach,"纳尔和兰博谁更强",null).contains("想比较"));
        var calls=new int[1];
        var fake=new DeepSeek(store,knowledge,body->{
            assertTrue(body.contains("纳尔") && body.contains("兰博") && !body.contains("蒙多"));
            String text=switch (++calls[0]) {
                case 1 -> "需要保护时选纳尔[1]，需要分割阵型时选兰博[2]。";
                case 2 -> "纳尔[1]，兰博[3]。";
                case 3 -> "纳尔更好[1]。";
                default -> "胜率80%[1][2]";
            };
            return new DeepSeek.Reply(200,JSON.writeValueAsString(Map.of("choices",
                List.of(Map.of("message",Map.of("content",text))))));
        });
        var coach=new Coach(store,knowledge,new CoachModel(fake));
        var question=new Coach.Question("纳尔和兰博谁更适合打团",new Coach.Context("DrMundo",null,null));
        coach.ask(question,true,false).publish(new Sse(OutputStream.nullOutputStream()));
        coach.ask(question,false,true).publish(new Sse(OutputStream.nullOutputStream()));
        coach.ask(new Coach.Question("蒙多打阿狸和格温谁更难打",null),true,true)
            .publish(new Sse(OutputStream.nullOutputStream()));
        assertEquals(0,calls[0]);
        for (int i=1;i<=4;i++) {
            var out=new ByteArrayOutputStream();
            coach.ask(question,true,true).publish(new Sse(out));
            var stream=out.toString(StandardCharsets.UTF_8);
            assertEquals(i,calls[0]);
            assertEquals(i==1,stream.contains("event: summary"),stream);
            assertTrue(stream.contains("event: extract") && stream.contains("event: done"));
        }
    }

    private static String turn(Coach coach,String q,Coach.Context ctx) throws IOException {
        var out=new ByteArrayOutputStream();
        coach.ask(new Coach.Question(q,ctx),true).publish(new Sse(out));
        String stream=out.toString(StandardCharsets.UTF_8);
        assertTrue(stream.contains("event: done"),q);
        return stream;
    }

    private static Coach.Context returnedContext(String stream) {
        return JSON.readValue(stream.split("event: context\\ndata: ",2)[1].split("\\n",2)[0],Coach.Context.class);
    }

    private static void compareTopics(Coach coach) throws IOException {
        String match=turn(coach,"蒙多打格温和剑魔哪个更难打？",null);
        assertTrue(match.contains("DrMundo/ban/Gwen") && match.contains("DrMundo/ban/Aatrox"));
        String team=turn(coach,"纳尔和兰博谁更适合打团？",returnedContext(match));
        assertTrue(team.contains("Gnar/团战") && team.contains("Rumble/团战") && !team.contains("DrMundo"),"团战对比串入上轮英雄");
        assertFalse(team.contains("禁用"));
        assertTrue(match.contains("持续") && match.contains("击飞") && match.contains("[1]") && match.contains("[2]"));
        assertTrue(team.contains("控制") && team.contains("切断"));
        var ctx=returnedContext(team);
        assertNull(ctx.ally());
        assertNull(ctx.enemy());
        String build=turn(coach,"那出装呢？",ctx);
        assertTrue(build.contains("Gnar/出装") && build.contains("Rumble/出装"));
        assertTrue(turn(coach,"蒙多怕谁",returnedContext(build)).contains("DrMundo/ban/"));
        assertTrue(turn(coach,"纳尔和兰博谁更难打",null).contains("我方"));
        var pending=returnedContext(turn(coach,"格温和剑魔谁更难打",null));
        assertTrue(turn(coach,"我玩蒙多",pending).contains("DrMundo/ban/Gwen"));
        String mixed=turn(coach,"蒙多打格温和纳尔谁更难打",null);
        assertTrue(mixed.contains("DrMundo/ban/Gwen") && mixed.contains("DrMundo/vs/Gnar/3"));
        String partial=turn(coach,"蒙多打格温和阿狸谁更难打",null);
        assertTrue(partial.contains("格温") && partial.contains("缺少") && !partial.contains("更怕"));
        assertTrue(turn(coach,"纳尔和兰博谁更适合打团",null).contains("Rumble/团战"));
    }

    // 像前端一样逐轮回传 SSE 上下文，不手动补齐英雄身份。
    private static void checkOpponentSwitch(Coach coach) throws IOException {
        Coach.Context previous=null;
        var questions=List.of("蒙多怕谁？","那只能禁一个呢？","我为什么怕格温？","那我应该怎么打她？",
            "六级之后呢？","那出装呢？","如果对面换成剑魔呢？");
        var evidence=List.of("DrMundo/ban/","DrMundo/ban/","DrMundo/ban/Gwen","DrMundo/vs/Gwen/",
            "DrMundo/vs/Gwen/2","DrMundo/出装","DrMundo/vs/Aatrox/");
        for (int i=0;i<questions.size();i++) {
            var out=new ByteArrayOutputStream();
            coach.ask(new Coach.Question(questions.get(i),previous),true).publish(new Sse(out));
            String stream=out.toString(StandardCharsets.UTF_8);
            var data=stream.split("event: context\\ndata: ",2)[1].split("\\n",2)[0];
            previous=JSON.readValue(data,Coach.Context.class);
            assertEquals(new Coach.Context("DrMundo",i<2?null:i==6?"Aatrox":"Gwen",null),previous,questions.get(i));
            assertTrue(stream.contains(evidence.get(i)) && stream.contains("event: extract"),questions.get(i));
            if (i==6) assertFalse(stream.contains("反选"));
        }
    }

    // Check only the displayed answer. The sources event already contained both names.
    private static String answerText(Coach coach,String question) throws IOException {
        return answerText(coach,question,null);
    }

    private static String answerText(Coach coach,String question,Coach.Context context) throws IOException {
        var out=new ByteArrayOutputStream();
        coach.ask(new Coach.Question(question,context),true).publish(new Sse(out));
        StringBuilder answer=new StringBuilder();
        for (String event:out.toString(StandardCharsets.UTF_8).split("\n\n")) {
            var parts=event.split("\ndata: ",2);
            if (parts[0].equals("event: extract")) answer.setLength(0);
            if (parts[0].equals("event: extract") || parts[0].equals("event: delta"))
                answer.append(JSON.readValue(parts[1],String.class));
        }
        assertFalse(answer.isEmpty(),question);
        return answer.toString();
    }
}
