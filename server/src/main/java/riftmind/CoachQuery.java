package riftmind;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** Only trusted catalog IDs and validated tool names may become retrieval filters. */
record CoachQuery(String intent, Format format, String rewritten, List<String> heroes) {
    enum Format { SINGLE, LIST, EXPLAIN, COMPARE }
    private static final Pattern ONE=Pattern.compile("最怕|最克制|最适合|最该|最值得|优先|首选|只.{0,4}(一|1)|推荐一个|必须.*禁");
    private static final Pattern FEAR=Pattern.compile("怕谁|怕哪些|怕什么英雄|怕什么人|不好打谁|不好处理|选什么.*难受|难打的对局|禁谁|禁用|只能禁|禁一个");
    private static final Pattern WHY=Pattern.compile("为什么.*怕|为何.*怕|为啥.*怕|怕.+的原因|怕.+什么|怕.+哪点");
    private static final Pattern COMPARE=Pattern.compile("对比|比较|哪个更|谁更|谁难打|哪个难打");
    private static final Map<String,Format> TYPES=Map.of("列举",Format.LIST,"单选",Format.SINGLE,
        "解释",Format.EXPLAIN,"对比",Format.COMPARE);
    static boolean comparing(String q) { return COMPARE.matcher(q).find(); }
    static boolean explaining(String q) { return WHY.matcher(q).find(); }
    static boolean listing(String q) { return FEAR.matcher(q).find(); }

    record Understanding(CoachPlan plan, Map<String,Format> formats, List<String> targets) {}

    static Understanding understand(Catalog c,Coach.Context ctx,String q,boolean gank,CoachModel model) {
        var targets=Knowledge.mentioned(c,q).stream().filter(id->!id.equals(ctx.ally()) && !id.equals(ctx.jungle())).toList();
        var options=new ArrayList<String>();
        for (String tool:CoachPlan.options(ctx)) {
            if (tool.equals("禁用") || tool.equals("反选")) {
                options.add(tool+"·列举");
                options.add(tool+"·单选");
                if (ctx.enemy()!=null) options.add(tool+"·解释");
                if (targets.size()==2) options.add(tool+"·对比");
            } else options.add(tool);
        }
        String prompt="我方="+name(c,ctx.ally())+" 对手="+name(c,ctx.enemy())+" 敌方打野="+name(c,ctx.jungle())+" 问题="+q;
        List<String> proposed;
        try { proposed=model==null ? List.of() : model.plan(prompt,options); }
        catch (IOException unavailable) { proposed=List.of(); }
        var formats=new LinkedHashMap<String,Format>();
        if (proposed.size()<=CoachPlan.LIMIT && options.containsAll(proposed)) {
            for (String item:proposed) {
                String[] parts=item.split("·",2);
                if (formats.containsKey(parts[0])) { formats.clear(); break; }
                formats.put(parts[0],parts.length==1 ? Format.SINGLE : TYPES.get(parts[1]));
            }
        }
        String routing=q;
        if (explaining(q) || listing(q) || (comparing(q) && targets.size()==2 && !q.contains("反选")))
            routing+="禁用";
        var plan=CoachPlan.build(routing,ctx,gank,List.copyOf(formats.keySet()));
        if (model!=null && model.enabled() && plan.mode().equals("规则规划"))
            plan=new CoachPlan("DeepSeek 未采纳 · 规则兜底",plan.steps(),plan.skipped());
        return new Understanding(plan,formats,targets);
    }

    private static String name(Catalog c,String id) { return id==null?"未指定":c.hero(id).name(); }

    static CoachQuery rewrite(Catalog c,Coach.Context ctx,Understanding u,String q,String tool,String stage) {
        String subject=tool.equals("防抓")?ctx.jungle():ctx.ally();
        String hero=name(c,subject);
        if (tool.equals("对线"))
            return new CoachQuery(tool,Format.SINGLE,hero+"打"+name(c,ctx.enemy())+" 对线"+stage+" "+q,List.of(subject,ctx.enemy()));
        if (!tool.equals("禁用") && !tool.equals("反选"))
            return new CoachQuery(tool,Format.SINGLE,hero+" "+tool+" "+q,List.of(subject));
        boolean ban=tool.equals("禁用");
        Format format=u.formats().getOrDefault(tool,Format.LIST);
        if (comparing(q) && u.targets().size()==2) format=Format.COMPARE;
        else if (explaining(q) || (u.targets().size()==1 && ctx.enemy()!=null && !listing(q))) format=Format.EXPLAIN;
        else if (ONE.matcher(q).find()) format=Format.SINGLE;
        else if (q.contains("怕谁") || q.contains("谁克制") || q.contains("哪些")) format=Format.LIST;
        var ids=new ArrayList<>(List.of(subject));
        String rewritten=switch(format) {
            case EXPLAIN -> {
                if(ctx.enemy()!=null) ids.add(ctx.enemy());
                yield ban?hero+"为什么怕"+name(c,ctx.enemy())+"，如何应对":name(c,ctx.enemy())+"如何克制"+hero;
            }
            case COMPARE -> {
                ids.addAll(u.targets());
                yield hero+" "+tool+"对比 "+String.join("、",u.targets().stream().map(t->name(c,t)).toList());
            }
            case SINGLE -> ban?hero+"优先禁用谁":"优先反选谁克制"+hero;
            case LIST -> ban?hero+"怕谁 建议禁用哪些英雄及应对方法":"谁克制"+hero+" 反选英雄及风险";
        };
        return new CoachQuery(tool,format,rewritten,List.copyOf(ids));
    }
}
