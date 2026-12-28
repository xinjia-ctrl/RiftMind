package riftmind;

import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

final class CoachOrderTest {
    private static final class Score {
        int ok,wrong,failed;
        void check(java.util.function.BooleanSupplier correct) {
            try { if (correct.getAsBoolean()) ok++; else wrong++; }
            catch (RuntimeException ex) { failed++; }
        }
        void report(String label) {
            System.out.printf("语序 · %s 正确 %d 错误 %d 异常 %d%n",label,ok,wrong,failed);
        }
    }

    static void run(CatalogStore store, Knowledge knowledge) throws IOException {
        var c=store.current();
        var byAlly=new LinkedHashMap<String,Set<String>>();
        Score permutations=new Score();
        Score first=new Score(),last=new Score(),prefix=new Score(),suffix=new Score();
        for (var m:c.snapshot().matches()) {
            byAlly.computeIfAbsent(m.ally(),key->new LinkedHashSet<>()).add(m.enemy());
            String lane="我拿"+c.hero(m.ally()).name()+"对线"+c.hero(m.enemy()).name()+"怎么打";
            var expected=new Coach.Context(m.ally(),m.enemy(),"Vi");
            var parts=List.of("我拿"+c.hero(m.ally()).name(),"对线"+c.hero(m.enemy()).name(),"敌方打野是蔚");
            for (int i=0;i<3;i++) for (int j=0;j<3;j++) if (i!=j) {
                String text=parts.get(i)+parts.get(j)+parts.get(3-i-j)+"怎么打";
                permutations.check(()->expected.equals(Coach.resolve(c,Knowledge.normalize(text),null)));
            }
            first.check(()->expected.equals(Coach.resolve(c,Knowledge.normalize("敌方打野是蔚，"+lane),null)));
            last.check(()->expected.equals(Coach.resolve(c,Knowledge.normalize(lane+"，敌方打野是蔚"),null)));
        }
        byAlly.forEach((ally,others)->{
            if (others.size()<2) return;
            var pair=others.stream().limit(2).toList();
            String me="我玩"+c.hero(ally).name();
            String compare=c.hero(pair.get(0)).name()+"和"+c.hero(pair.get(1)).name()+"哪个更难打";
            var expected=new CoachComparison("对线难度",ally,pair);
            prefix.check(()->expected.equals(CoachDialogue.parse(c,Knowledge.normalize(me+"，"+compare),null).comparison()));
            suffix.check(()->expected.equals(CoachDialogue.parse(c,Knowledge.normalize(compare+"？"+me),null).comparison()));
        });
        permutations.report("三个分句全排列");
        assertEquals(c.snapshot().matches().size()*6,permutations.ok);
        first.report("打野在前");last.report("打野在后");prefix.report("我方在前");suffix.report("我方在后");
        assertEquals(c.snapshot().matches().size(),first.ok);assertEquals(first.ok,last.ok);
        assertEquals(byAlly.values().stream().filter(set->set.size()>=2).count(),prefix.ok);assertEquals(prefix.ok,suffix.ok);
        checkStream(store,knowledge);
        checkEvidence(store,knowledge);
        var coach=new Coach(store,knowledge,null);
        var cases=java.nio.file.Files.readAllLines(java.nio.file.Path.of("../knowledge/evidence.tsv"));
        for (String row:cases) {
            var pair=row.split("\t");
            ask(coach,pair[0],false);
            assertEquals(pair[1],coach.metrics().recent().get(0).outcome(),pair[0]);
        }
        System.out.println("证据分类通过 "+cases.size()+" 条");
    }

    private static void checkEvidence(CatalogStore store,Knowledge knowledge) throws IOException {
        var coach=new Coach(store,knowledge,new CoachModel(null) {
            @Override boolean enabled() { return true; }
            @Override Summary synthesize(String q,List<Knowledge.Doc> docs) {
                return fail("部分依据不能用于生成完整建议");
            }
        });
        var out=new ByteArrayOutputStream();
        coach.ask(new Coach.Question("我玩纳尔打青钢影，六级后怎么防止她配合打野越塔？",null),true,true)
            .publish(new Sse(out));
        String stream=out.toString(StandardCharsets.UTF_8);
        assertTrue(stream.contains("部分回答") && stream.contains("防范对手与打野联手越塔")
            && stream.contains("Gnar/vs/Camille/2"),stream);
        assertEquals(0,coach.metrics().answered());
        assertEquals(1,coach.metrics().partial());
        var withJungle=ask(coach,"我玩纳尔打青钢影，六级后怎么防止她配合盲僧打野越塔？",false);
        assertTrue(withJungle.contains("部分回答") && withJungle.contains("LeeSin/防抓"),withJungle);
        out.reset();
        coach.ask(new Coach.Question("那六级后被越塔怎么办",new Coach.Context("Gnar","Camille",null)),false)
            .publish(new Sse(out));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("部分回答"));
        assertTrue(ask(coach,"纳尔打青钢影六级后怎么打",false).contains("已回答"));
        assertTrue(ask(coach,"纳尔打阿木木三级",false).contains("依据不足"));
        assertEquals(1,coach.metrics().insufficient());
        assertEquals(1,coach.metrics().answered());
        assertTrue(ask(coach,"纳尔打青钢影什么时候回城",false).contains("部分回答"));
        var attack=new Knowledge.Doc("a","对线","A","B","六级","确认撤退路线再越塔");
        var defense=new Knowledge.Doc("b","对线","A","B","六级","敌方打野配合越塔时提前撤退");
        assertFalse(CoachEvidence.applicable("怎么防越塔",attack));
        assertTrue(CoachEvidence.applicable("怎么主动越塔",attack));
        assertEquals(1,CoachEvidence.coverage("被越塔怎么办",defense));

        // 场景证据必须覆盖问题本身，而不是仅仅命中同一英雄或阶段。
        var freeze=new Knowledge.Doc("freeze","对线","Gnar","Camille","三级 · 控线","把兵线留在塔前，只补尾刀，避免把线推过去。");
        var recall=new Knowledge.Doc("recall","对线","Gnar","Camille","六级 · 回城","先推线再回城补给，减少损失兵线。");
        var ward=new Knowledge.Doc("ward","对线","Gnar","Camille","开局 · 视野","开局在河道入口插眼，观察敌方打野动向。");
        var generic=new Knowledge.Doc("generic","对线","Gnar","Camille","六级 · 对线","六级后利用射程压制对手，注意自身状态。");
        assertEquals(1,CoachEvidence.coverage("纳尔打青钢影三级怎么冻线",freeze));
        assertEquals(1,CoachEvidence.coverage("纳尔打青钢影六级什么时候回城",recall));
        assertEquals(1,CoachEvidence.coverage("纳尔打青钢影开局在哪里插眼",ward));
        assertEquals(0,CoachEvidence.coverage("纳尔打青钢影六级什么时候回城",generic));
        assertTrue(CoachEvidence.applicable("怎么防越塔",defense));
        assertFalse(CoachEvidence.applicable("怎么防越塔",attack));
        assertEquals(List.of(defense,attack),GuideReranker.local(null).rank("防越塔",List.of(attack,defense)));
    }

    private static String ask(Coach coach,String q,boolean cloud) throws IOException {
        var out=new ByteArrayOutputStream();
        coach.ask(new Coach.Question(q,null),cloud).publish(new Sse(out));
        String stream=out.toString(StandardCharsets.UTF_8);
        assertTrue(stream.contains("event: done"),stream);
        return stream;
    }

    private static void checkStream(CatalogStore store,Knowledge knowledge) throws IOException {
        String lane="我拿纳尔对线青钢影怎么打";
        var coach=new Coach(store,knowledge,null);
        for (String q:List.of("敌方打野是蔚，"+lane,lane+"，敌方打野是蔚",
                "我拿纳尔，打野是蔚，对线青钢影怎么打","青钢影是对手，我玩纳尔，蔚来抓怎么办")) {
            String stream=ask(coach,q,false);
            assertTrue(stream.contains("Gnar/vs/Camille/") && stream.contains("Vi/防抓"),stream);
        }
        for (String q:List.of("我玩蒙多，格温和剑魔哪个更难打","格温和剑魔哪个更难打？我玩蒙多")) {
            String stream=ask(coach,q,false);
            assertTrue(stream.contains("DrMundo/ban/Gwen") && stream.contains("DrMundo/ban/Aatrox"),stream);
        }
        String valid="""
            {"intent":"MATCHUP_ANALYSIS","ally":"Gnar","enemy":"Camille","enemyJungler":"Vi","topics":["LANING","ANTI_GANK"]}
            """;
        var responses=new ArrayDeque<>(List.of(valid,valid.replace("Vi","Gnar"),valid.replace("Camille","LeeSin"),
            valid.replace("LANING","UNKNOWN"),"不是 JSON","""
            {"intent":"MATCHUP_COMPARISON","ally":"DrMundo","opponents":["Gwen","Aatrox"],"topics":["DIFFICULTY"]}
            """));
        var simulated=new Coach(store,knowledge,new CoachModel(new DeepSeek(store,knowledge,body->{
            assertTrue(body.contains("候选ID与名称"));
            String reply=responses.remove();
            return new DeepSeek.Reply(200,tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(
                Map.of("choices",List.of(Map.of("message",Map.of("content",reply))))));
        })));
        String ambiguous="蔚在野区，青钢影在上路，纳尔是我，这局该怎么办";
        assertTrue(ask(simulated,ambiguous,false).contains("请注明"));
        String resolved=ask(simulated,ambiguous,true);
        assertTrue(resolved.contains("DeepSeek + 角色校验") && resolved.contains("Gnar/vs/Camille/") && resolved.contains("Vi/防抓"),resolved);
        for (int i=0;i<4;i++) {
            String fallback=ask(simulated,"敌方打野是蔚，"+lane,true);
            assertTrue(fallback.contains("规则兜底") && fallback.contains("Gnar/vs/Camille/") && fallback.contains("Vi/防抓"));
        }
        String comparison=ask(simulated,"格温和剑魔碰上哪个更坐牢？蒙多是我",true);
        assertTrue(comparison.contains("DrMundo/ban/Gwen") && comparison.contains("DrMundo/ban/Aatrox"));
        assertTrue(responses.isEmpty());
    }
}
