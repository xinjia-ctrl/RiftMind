package riftmind;

import riftmind.knowledge.Doc;

import java.util.*;
import java.util.regex.Pattern;

/** Check the original question, not the terms added by the tool planner. */
final class CoachEvidence {
    private record Scenario(String label,Pattern question,Pattern support) {
        Scenario(String label,String question,String support) {
            this(label,Pattern.compile(question),Pattern.compile(support));
        }
    }
    private static final Scenario DEFEND=new Scenario("防越塔",
        "(防|避免|阻止|应对|反制|被|对面|敌方|他们|她配合|他配合).{0,16}(越塔|越我|强杀我)|越塔(怎么防|怎么办|如何防|强杀我)",
        "防.{0,4}越塔|被越塔|反越塔|对面.{0,6}越塔|敌方.{0,6}越塔|越塔时.{0,8}(退|撤|反打)");
    private static final List<Scenario> SCENARIOS=List.of(DEFEND,
        new Scenario("控线","控线|冻线|卡线","控线|冻线|卡线|兵线.{0,6}(留|控|停)|只补尾刀"),
        new Scenario("回城时机","何时回城|什么时候回城|回城时机|什么时候回家","回城|回家补给"),
        new Scenario("视野布置","哪里插眼|在哪.{0,3}做眼|眼位|哪.{0,3}放眼","眼位|放眼|做眼|布置视野|插眼"));
    private static final Pattern ATTACK=Pattern.compile("再越塔|主动越塔|配合.{0,5}越塔|越塔击杀|越塔强杀");

    static boolean defensive(String query) { return DEFEND.question.matcher(query).find(); }

    static boolean applicable(String query,Doc doc) {
        return !defensive(query) || !ATTACK.matcher(doc.text()).find() || DEFEND.support.matcher(doc.text()).find();
    }

    static int coverage(String query,Doc doc) {
        int count=0;
        for (var s:SCENARIOS)
            if (s.question.matcher(query).find() && s.support.matcher(doc.text()).find()) count++;
        return count;
    }

    static String gap(String query,List<Doc> docs,CoachMetrics.Run run) {
        if (run.steps.isEmpty()) return "";
        var missing=new ArrayList<String>();
        for (var s:SCENARIOS) {
            if (!s.question.matcher(query).find()) continue;
            boolean coordinated=s==DEFEND && CoachDialogue.gankQuestion(query);
            boolean covered=docs.stream().anyMatch(d->s.support.matcher(d.text()).find()
                && (!coordinated || d.text().matches("(?s).*(打野|两人|双人|多人|联动|配合).*")));
            if (!covered) missing.add(coordinated?"防范对手与打野联手越塔":s.label);
        }
        if (!missing.isEmpty()) return "现有攻略没有直接说明「"+String.join("、",missing)+"」的具体做法。";
        if (run.steps.stream().anyMatch(step->step.hits()==0)) return "部分查询未找到对应攻略。";
        if (run.incomplete) return "本轮未查全所需的攻略。";
        return "";
    }
}
