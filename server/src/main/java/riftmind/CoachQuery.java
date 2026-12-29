package riftmind;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** Only trusted catalog IDs and validated tool names may become retrieval filters. */
record CoachQuery(String intent, Format format, String rewritten, List<String> heroes) {
    enum Format { SINGLE, LIST, EXPLAIN, COMPARE }
    private static final Pattern ONE=Pattern.compile("最怕|最克制|最适合|最该|最值得|优先|首选|只.{0,4}(一|1)|推荐一个|必须.*禁");
    private static final Pattern FEAR=Pattern.compile("怕谁|怕哪些|怕什么英雄|怕什么人|不好打谁|不好处理|选什么.*难受|难打的对局|最难打谁|禁谁|禁用|只能禁|禁一个");
    private static final Pattern WHY=Pattern.compile("为什么.*怕|为何.*怕|为啥.*怕|怕.+的原因|怕.+什么|怕.+哪点");
    private static final Pattern COMPARE=Pattern.compile("对比|比较|哪个更|谁更|谁难打|哪个难打");
    private static final Map<String,Format> TYPES=Map.of("列举",Format.LIST,"单选",Format.SINGLE,
        "解释",Format.EXPLAIN);
    static boolean comparing(String q) { return COMPARE.matcher(q).find(); }
    static boolean explaining(String q) { return WHY.matcher(q).find(); }
    static boolean listing(String q) { return FEAR.matcher(q).find(); }

    record Understanding(CoachPlan plan, Map<String,Format> formats, List<String> targets, Coach.Context context) {}

    static Understanding understand(Catalog c,Coach.Context ctx,String q,boolean gank,CoachModel model) {
        return understand(c,ctx,q,gank,model,null);
    }

    static Understanding understand(Catalog c,Coach.Context ctx,String q,boolean gank,CoachModel model,Coach.Context previous) {
        return understand(c,ctx,q,gank,model,previous,null);
    }

    static Understanding understand(Catalog c,Coach.Context ctx,String q,boolean gank,CoachModel model,
                                    Coach.Context previous,Knowledge knowledge) {
        return understand(c,ctx,q,gank,model,previous,knowledge,null);
    }

    static Understanding understand(Catalog c,Coach.Context ctx,String q,boolean gank,CoachModel model,
                                    Coach.Context previous,Knowledge knowledge,LocalPlanner local) {
        var mentioned=Knowledge.mentioned(c,q);
        var targets=targets(mentioned,ctx);
        var options=new ArrayList<String>();
        for (String tool:CoachPlan.options(ctx)) {
            if (tool.equals("禁用") || tool.equals("反选")) {
                options.add(tool+"·列举");
                options.add(tool+"·单选");
                if (ctx.enemy()!=null && ctx.ally()!=null) options.add(tool+"·解释");
            } else options.add(tool);
        }
        var roles=new HashMap<String,String>();
        if (!gank && mentioned.size()<=2) {
            for (String id:mentioned) {
                roles.put("我方·"+name(c,id),id);
                roles.put("敌方·"+name(c,id),id);
            }
            options.addAll(roles.keySet());
        }
        String history=previous==null?"无":"我方="+name(c,previous.ally())+" 对手="+name(c,previous.enemy());
        String prompt="上轮视角="+history+" 本轮提及="+mentioned.stream().map(id->name(c,id)).toList()+" 问题="+q;
        List<String> proposed;
        try { proposed=model==null ? List.of() : model.plan(prompt,options); }
        catch (IOException unavailable) { proposed=List.of(); }
        boolean localAttempt=local!=null && proposed.isEmpty() && ctx.ally()!=null &&
            !listing(q) && !explaining(q) && !CoachDialogue.counterRequest(q) && !CoachDialogue.enemyPick(q);
        if (localAttempt) proposed=local.plan(prompt,options);
        var roleLabels=proposed.stream().filter(roles::containsKey).toList();
        proposed=proposed.stream().filter(item->!roles.containsKey(item)).toList();
        var formats=new LinkedHashMap<String,Format>();
        if (proposed.size()<=CoachPlan.LIMIT && options.containsAll(proposed)) {
            for (String item:proposed) {
                String[] parts=item.split("·",2);
                if (formats.containsKey(parts[0])) { formats.clear(); break; }
                formats.put(parts[0],parts.length==1 ? Format.SINGLE : TYPES.get(parts[1]));
            }
        }
        // 模型仅能分配本轮提及的英雄。无效角色组合整轮回退。
        if (!formats.isEmpty() && !roleLabels.isEmpty()) {
            String ally=null,enemy=null;
            for (String label:roleLabels) {
                if (label.startsWith("我方·")) ally=roles.get(label);
                else enemy=roles.get(label);
            }
            int distinctRoles=(ally==null?0:1)+(enemy==null?0:1);
            boolean reversed=CoachDialogue.enemyPick(q) && ctx.enemy()!=null &&
                (ctx.enemy().equals(ally) || (enemy!=null && !enemy.equals(ctx.enemy())));
            if (roleLabels.size()!=distinctRoles || Objects.equals(ally,enemy) || reversed) {
                formats.clear();
            } else if (formats.containsKey("反选") && enemy!=null && !listing(q) && !explaining(q)) {
                if (ally==null && previous!=null && !enemy.equals(previous.ally())) ally=previous.ally();
                if (ally==null && formats.size()>1) formats.clear();
                if (!formats.isEmpty()) ctx=new Coach.Context(ally,enemy,null);
            } else if (formats.containsKey("对线") && ally!=null && enemy!=null) {
                ctx=new Coach.Context(ally,enemy,null);
            }
            targets=targets(mentioned,ctx);
        }
        String routing=q;
        if (explaining(q) || listing(q))
            routing+="禁用";
        String subject=ctx.ally();
        var plan=CoachPlan.build(routing,ctx,gank,List.copyOf(formats.keySet()),false,
            ()->knowledge==null ? Optional.empty() : knowledge.inferGuide(c,q,subject),localAttempt);
        if (localAttempt && plan.mode().startsWith("DeepSeek"))
            plan=new CoachPlan("本机 Qwen + 规则校验",plan.steps(),plan.skipped());
        else if (localAttempt && plan.mode().equals("规则规划"))
            plan=new CoachPlan("本机 Qwen 未采纳 · 规则兜底",plan.steps(),plan.skipped());
        else if (model!=null && model.enabled() && plan.mode().equals("规则规划"))
            plan=new CoachPlan("DeepSeek 未采纳 · 规则兜底",plan.steps(),plan.skipped());
        return new Understanding(plan,formats,targets,ctx);
    }

    private static List<String> targets(List<String> ids,Coach.Context ctx) {
        return ids.stream().filter(id->!id.equals(ctx.ally()) && !id.equals(ctx.jungle())).toList();
    }

    private static String name(Catalog c,String id) { return id==null?"未指定":c.hero(id).name(); }

    static CoachQuery rewrite(Catalog c,Coach.Context ctx,Understanding u,String q,String tool,String stage) {
        boolean counter=tool.equals("反选") && ctx.enemy()!=null;
        String subject=counter?ctx.enemy():tool.equals("防抓")?ctx.jungle():ctx.ally();
        String hero=name(c,subject);
        if (tool.equals("对线"))
            return new CoachQuery(tool,stage.isEmpty()?Format.LIST:Format.SINGLE,hero+"打"+name(c,ctx.enemy())+" 对线"+stage+" "+q,List.of(subject,ctx.enemy()));
        if (!tool.equals("禁用") && !tool.equals("反选"))
            return new CoachQuery(tool,Format.SINGLE,hero+" "+tool+" "+q,List.of(subject));
        boolean ban=tool.equals("禁用");
        Format format=u.formats().getOrDefault(tool,Format.LIST);
        // 只报敌方选人的场景不能让上轮我方英雄把列表缩成一组对局。
        if (counter && (CoachDialogue.enemyPick(q) || (format==Format.EXPLAIN && ctx.ally()==null)))
            format=Format.LIST;
        if (ban && (explaining(q) || (u.targets().size()==1 && ctx.enemy()!=null && !listing(q)))) format=Format.EXPLAIN;
        else if (ONE.matcher(q).find()) format=Format.SINGLE;
        else if (q.contains("怕谁") || q.contains("谁克制") || q.contains("哪些")) format=Format.LIST;
        var ids=new ArrayList<>(List.of(subject));
        String rewritten=switch(format) {
            case EXPLAIN -> {
                String other=counter?ctx.ally():ctx.enemy();
                if(other!=null) ids.add(other);
                yield ban?hero+"为什么怕"+name(c,ctx.enemy())+"，如何应对":name(c,other)+"如何克制"+hero;
            }
            case COMPARE -> throw new IllegalStateException("对比由独立检索计划处理");
            case SINGLE -> ban?hero+"优先禁用谁":"优先反选谁克制"+hero;
            case LIST -> ban?hero+"怕谁 建议禁用哪些英雄及应对方法":"谁克制"+hero+" 反选英雄及风险";
        };
        return new CoachQuery(tool,format,rewritten,List.copyOf(ids));
    }
}
