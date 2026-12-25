package riftmind;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

/** 固定样本只检验规划、证据与输出契约，不评判游戏策略。 */
final class CoachEvaluation {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private record Case(String question,Coach.Context context,List<String> tools,List<String> ids) {}
    private static Case one(String q,String tool,String id) {
        return new Case(q,null,List.of(tool),List.of(id));
    }
    static void run(CatalogStore store,Knowledge knowledge) throws Exception {
        var offline=new CoachModel(new MockEnvironment());
        var coach=new Coach(store,knowledge,offline);
        var context=new Coach.Context("Gnar","Camille","LeeSin");
        var cases=List.of(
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
        for (var item:cases) {
            var out=new ByteArrayOutputStream();
            coach.ask(new Coach.Question(item.question(),item.context())).getBody().writeTo(out);
            var tools=new ArrayList<String>();
            List<Knowledge.Doc> sources=List.of();
            int answers=0;
            String stream=out.toString(StandardCharsets.UTF_8);
            assertTrue(stream.contains("event: done"),item.question());
            for (var event:stream.split("\n\n")) {
                var parts=event.split("\ndata: ",2);
                switch(parts[0]) {
                    case "event: tool" -> { tools.add(JSON.readValue(parts[1],String.class)); sources=List.of(); }
                    case "event: sources" -> sources=List.of(JSON.readValue(parts[1],Knowledge.Doc[].class));
                    case "event: extract" -> {
                        var text=JSON.readValue(parts[1],String.class);
                        if (sources.stream().anyMatch(d->text.equals(d.title()+"\n"+d.text()))) grounded++;
                        var target=item.ids().get(answers++);
                        if (!sources.isEmpty() && (target.endsWith("/") ? sources.get(0).id().startsWith(target)
                            : sources.get(0).id().equals(target))) hits++;
                    }
                }
            }
            if (tools.equals(item.tools())) routes++;
            else System.err.println(item.question()+" 实际工具 "+tools);
            total+=item.ids().size();
            assertEquals(item.ids().size(),answers,item.question());
        }
        System.out.printf("教练固定集 · 规则规划 %d/%d · 首条证据匹配 %d/%d · 原文一致 %d/%d%n",
            routes,cases.size(),hits,total,grounded,total);
        assertEquals(cases.size(),routes);
        assertEquals(total,hits);
        assertEquals(total,grounded);
        var stats=coach.metrics().getBody();
        assertEquals(total,stats.lookups());
        assertEquals(total,stats.hits());
        assertEquals(0,stats.fallbacks());
        assertEquals(10,stats.recent().size());
        assertFalse(JSON.writeValueAsString(stats).contains("纳尔"));
        var stub=new CoachModel(new MockEnvironment()) {
            @Override boolean enabled() { return true; }
        };
        var fallback=new Coach(store,knowledge,stub);
        fallback.ask(new Coach.Question("纳尔出装",null)).getBody().writeTo(OutputStream.nullOutputStream());
        assertEquals(1,fallback.metrics().getBody().fallbacks());
        assertThrows(IOException.class,()->coach.ask(new Coach.Question("纳尔出装",null)).getBody()
            .writeTo(new OutputStream(){ public void write(int b) throws IOException {throw new IOException();} }));
        assertEquals(1,coach.metrics().getBody().interrupted());
        var simulated=new CoachModel(new MockEnvironment()) {
            @Override boolean enabled() { return true; }
            @Override boolean answer(String q,List<String> items,Sink sink) throws IOException {
                sink.send(items.get(0));
                return true;
            }
        };
        var mixed=new Coach(store,knowledge,simulated);
        for (String question:List.of("纳尔出装","纳尔打阿木木三级","实时胜率"))
            mixed.ask(new Coach.Question(question,null)).getBody().writeTo(OutputStream.nullOutputStream());
        var snapshot=mixed.metrics().getBody();
        assertEquals(2,snapshot.lookups());
        assertEquals(1,snapshot.hits());
        assertEquals(1,snapshot.answered());
        assertEquals(1,snapshot.modelAnswers());
        assertEquals(0,snapshot.fallbacks());
        var window=new CoachMetrics();
        for (int i=0;i<=100;i++) window.record(new CoachMetrics.Trace("t"+i,"仅提示",i,0,"规则",List.of()));
        assertEquals(100,window.snapshot().requests());
        assertEquals(95,window.snapshot().p95Ms());
    }
}
