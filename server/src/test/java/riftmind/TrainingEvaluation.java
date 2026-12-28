package riftmind;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** Fixed evaluation cases for whether selected training tasks are grounded and actionable. */
final class TrainingEvaluation {
    private record Case(String name,String question,ReviewTeam.TrainingTask task,
                        int expectedCandidates,Integer expectedCitation) {}

    private static TacticalReview.Card card(int number,String exercise,String source) {
        return new TacticalReview.Card(number,"纳尔","6:20 首次阵亡","关键词检索","14.24",
            source,"对线 · 六级","先确认敌方打野位置，再决定是否换血。",exercise,null);
    }

    private static int actionability(String text) {
        int score=0;
        if (text.matches("(?s).*(下局|每次|第一次|前两次|前10分钟|前 10 分钟).*")) score++;
        if (text.matches("(?s).*(确认|检查|回看|核对|记录|对照|比较|统计).*")) score++;
        if (text.matches("(?s).*(记录|核对|比较|统计|目标|是否|能否|检查).*")) score++;
        return score;
    }

    static void run(CatalogStore store,Knowledge knowledge) {
        var report=new ReviewAgent.Report("负局 2 场",List.of(
            new ReviewAgent.Row(2,"赵信",false,6,"首次阵亡 5:31",null)),
            "样本有限","2 场时间线",List.of());
        var memory=new ReviewAgent.Memory("XinZhao","JUNGLE",4,3,0,null);
        var memoryTask=new ReviewTeam.TrainingTask("最近前期阵亡偏多，下局练什么？",
            List.of("最近 3 场中 3 场前 10 分钟有阵亡"),report,List.of(),memory,"赵信 · 打野");
        var memoryCandidates=ReviewTeam.Training.candidates(memoryTask);
        assertFalse(memoryCandidates.isEmpty());
        assertTrue(memoryCandidates.get(0).text().contains("前 10 分钟"));
        assertTrue(memoryCandidates.get(0).text().contains("记录"));
        assertNull(memoryCandidates.get(0).citation());

        var groundedCard=card(2,
            "第2场 · 纳尔。下局前两次争夺中立资源时，若队友未到就不单独进河道。记录独自先手次数，目标 0 次。",
            "Gnar/vs/Camille/2");
        var cardTask=new ReviewTeam.TrainingTask("如何减少少人接战？",
            List.of("第2场 5:31 首次阵亡","攻略：先确认敌方打野位置"),
            report,List.of(groundedCard),null,"");
        var cardCandidates=ReviewTeam.Training.candidates(cardTask);
        assertEquals(1,cardCandidates.size());
        assertEquals(2,cardCandidates.get(0).citation());
        assertTrue(actionability(cardCandidates.get(0).text())==3,
            "训练任务应包含触发时机、具体动作和可核对结果");

        var cases=List.of(
            new Case("历史画像训练","前期阵亡偏多",memoryTask,memoryCandidates.size(),null),
            new Case("攻略证据训练","减少少人接战",cardTask,1,2));
        for (var item:cases) {
            var candidates=ReviewTeam.Training.candidates(item.task());
            assertEquals(item.expectedCandidates(),candidates.size(),item.name());
            if (item.expectedCitation()!=null)
                assertEquals(item.expectedCitation(),candidates.get(0).citation(),item.name());
        }

        var calls=new AtomicInteger();
        var mapper=tools.jackson.databind.json.JsonMapper.builder().build();
        var model=new DeepSeek(store,knowledge,body->{
            calls.incrementAndGet();
            assertTrue(body.contains("候选练习"));
            assertTrue(body.contains("下局前两次争夺中立资源"));
            assertTrue(body.contains("如何减少少人接战"));
            return new DeepSeek.Reply(200,mapper.writeValueAsString(Map.of("choices",
                List.of(Map.of("message",Map.of("content","{\\"choice\\":1}"))))));
        });
        var selected=new ReviewTeam.Training(model).ask(cardTask);
        assertFalse(selected.fallback());
        assertEquals(1,selected.count());
        assertEquals(2,selected.exercise().citation());
        assertEquals(1,calls.get());

        var invalid=new DeepSeek(store,knowledge,body->new DeepSeek.Reply(200,mapper.writeValueAsString(Map.of(
            "choices",List.of(Map.of("message",Map.of("content","{\\"choice\\":9}")))))));
        var fallback=new ReviewTeam.Training(invalid).ask(cardTask);
        assertTrue(fallback.fallback());
        assertEquals(cardCandidates.get(0),fallback.exercise());
        assertEquals(2,fallback.exercise().citation());

        System.out.printf("训练建议评测 · 场景 %d · 候选数 %d · 引用绑定与可执行性通过%n",
            cases.size(),memoryCandidates.size()+cardCandidates.size());
    }
}
