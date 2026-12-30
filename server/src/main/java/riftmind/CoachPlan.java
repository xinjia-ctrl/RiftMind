package riftmind;

import java.util.*;
import java.util.regex.Pattern;

/** 模型仅能建议工具顺序。英雄、阶段和调用预算由服务端决定。 */
record CoachPlan(String mode, List<String> steps, List<String> skipped) {
    static final int LIMIT = 4;
    static final List<String> STAGES = List.of("开局","三级","六级","撤退");
    static final List<String> BASE = List.of("打法","连招","团战","出装","加点","符文","禁用","反选");
    static final String KNOCKUP="(?:普攻|平a|普a).{0,10}(?:击飞|挑飞|打到空中|挑起)";
    static final String ENGAGE="切入?后排|队友跟进|五人抱团|五打五|5v5";
    private static final List<String> TERMS = List.of("打法|怎么玩","连招|接技能|技能顺序|按键次序|技能衔接","团战|开团",
        "装备|防具|出装|出什么|买什么|购物清单|神装","加点|点技能|主什么|主升|技能点优先|技能点该|技能点怎么|先升满","符文|天赋","禁用|怕谁|禁谁","克制|反选|谁打|谁好打");

    static String impliedTool(String q) {
        if (q.matches(".*(装备|出装|买什么|出什么|符文|加点|技能点|神装|购物清单).*")) return "";
        if (q.matches(".*"+KNOCKUP+".*")) return "连招";
        return q.matches(".*(?:"+ENGAGE+").*") ? "团战" : "";
    }

    static String focus(String raw,String full,String tool,String stage) {
        int index=BASE.indexOf(tool);
        if (index>=6 || (index<0 && !STAGES.contains(stage))) return full;
        Pattern intent=index<0 ? null : Pattern.compile(TERMS.get(index));
        var matches=Arrays.stream(raw.split("[，,。；;？?！!\n]|然后|接着|再说|最后"))
            .map(Knowledge::normalize)
            .filter(part->intent!=null ? intent.matcher(part).find() || tool.equals(impliedTool(part)) : GuideRanking.stageIndex(part,stage)>=0)
            .toList();
        return matches.size()==1 ? matches.get(0) : full;
    }

    static List<String> options(Coach.Context ctx) {
        var choices = new ArrayList<String>();
        if (ctx.ally()!=null) choices.addAll(BASE);
        else if (ctx.enemy()!=null) choices.add("反选");
        if (ctx.ally()!=null && ctx.enemy()!=null) choices.add("对线");
        if (ctx.jungle()!=null) choices.add("防抓");
        return choices;
    }

    static CoachPlan build(String q, Coach.Context ctx, boolean gank, List<String> proposed) {
        return build(q,ctx,gank,proposed,false);
    }

    static CoachPlan build(String q,Coach.Context ctx,boolean gank,List<String> proposed,boolean laning) {
        return build(q,ctx,gank,proposed,laning,Optional::empty,false);
    }

    static CoachPlan build(String q,Coach.Context ctx,boolean gank,List<String> proposed,boolean laning,
                           java.util.function.Supplier<Optional<String>> inferGuide,boolean local) {
        var allowed = options(ctx);
        var required = new LinkedHashSet<String>();
        var positions = new TreeMap<Integer,String>();
        if (ctx.ally()!=null) {
            for (int i=0;i<BASE.size();i++) {
                var match = Pattern.compile(TERMS.get(i)).matcher(q);
                if (match.find()) positions.put(match.start(),BASE.get(i));
            }
        }
        if (ctx.ally()!=null && ctx.enemy()==null && positions.isEmpty() && !gank) {
            String implied=impliedTool(q);
            if (!implied.isEmpty()) positions.put(0,implied);
        }
        // Resolve only unambiguous level timings, preserving the user's order.
        String timing = q.replace("抢三","三级").replace("抢六","六级")
            .replace("升到六","六级").replace("升到三","三级")
            .replace("什么时候该退","撤退").replace("什么时候该撤","撤退");
        var stages = STAGES.stream().filter(stage->GuideRanking.stageIndex(timing,stage)>=0)
            .sorted(Comparator.comparingInt(stage->GuideRanking.stageIndex(timing,stage))).toList();
        // 单英雄的“出门买什么”“有大招怎么连招”无需补充对手。
        boolean stageRequest=!stages.isEmpty() && (ctx.enemy()!=null || positions.isEmpty() || q.contains("换血") || q.contains("对拼"));
        if (ctx.ally()!=null && (laning || stageRequest || q.contains("对线") ||
            (ctx.enemy()!=null && q.matches(".*(换血|对拼|兵线|怎么打).*")))) required.add("对线");
        if (gank && ctx.jungle()!=null) required.add("防抓");
        required.addAll(positions.values());
        // 换对手时优先沿用我方英雄，明确询问选人、出装或阶段时保留具体意图。
        if (!gank && ctx.enemy()!=null && CoachDialogue.opponentChange(q) && required.isEmpty()
                && !CoachDialogue.counterRequest(q))
            required.add(ctx.ally()==null ? "反选" : "对线");
        boolean draft = CoachDialogue.enemyPick(q) && required.isEmpty()
            && !q.matches(".*(怎么打|对线|换血|对拼|兵线|三级|六级|我玩|我用).*");
        if (!gank && ctx.enemy()!=null && !CoachQuery.listing(q) && !CoachQuery.explaining(q)
                && (CoachDialogue.counterRequest(q) || draft))
            required.add("反选");
        boolean valid = !proposed.isEmpty() && proposed.size()<=LIMIT && allowed.containsAll(proposed)
            && new HashSet<>(proposed).size()==proposed.size();
        // A local suggestion cannot displace a single-hero guide supported by retrieval.
        if (local && valid && required.isEmpty() && !gank && ctx.ally()!=null && ctx.enemy()==null)
            inferGuide.get().ifPresent(required::add);
        var order = new LinkedHashSet<String>();
        // 明确问题优先保留所有指定项，开放问题允许模型组合多个工具。
        if (valid) for (var kind : proposed)
            if (required.contains(kind) || (required.isEmpty() && !gank)) order.add(kind);
        String mode = order.isEmpty() ? "规则规划" : "DeepSeek + 规则校验";
        order.addAll(required);
        if (order.isEmpty() && !gank && ctx.ally()!=null) {
            String fallback=ctx.enemy()!=null ? "对线" : inferGuide.get().orElse("打法");
            if (!fallback.equals("对线") && !fallback.equals("打法")) mode="检索辅助规划";
            order.add(fallback);
        }
        var steps = new ArrayList<String>();
        for (var kind : order) {
            if (kind.equals("对线") && !stages.isEmpty()) {
                for (String stage : stages) steps.add("对线 · "+stage);
            } else steps.add(kind);
        }
        return new CoachPlan(mode,steps.stream().limit(LIMIT).toList(),steps.stream().skip(LIMIT).toList());
    }
}
