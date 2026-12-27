package riftmind;

import java.io.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.json.JsonMapper;
import riftmind.Knowledge.Doc;

@RestController
@RequestMapping("/api/v1/coach")
public class Coach {
    public record Context(String ally, String enemy, String jungle,List<String> pair,Boolean awaitingAlly) {
        public Context(String ally,String enemy,String jungle) { this(ally,enemy,jungle,List.of(),false); }
        public Context {
            awaitingAlly=Boolean.TRUE.equals(awaitingAlly);
            if (pair==null) pair=List.of();
            if (!pair.isEmpty() && (pair.size()!=2 || pair.stream().anyMatch(Objects::isNull) || pair.get(0).equals(pair.get(1))))
                throw new IllegalArgumentException("比较对象须为两位不同英雄");
            pair=List.copyOf(pair);
        }
    }
    public record Question(String question, Context context) {}
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final CatalogStore store;
    private final Knowledge knowledge;
    private final CoachModel model;
    private final CoachMetrics metrics=new CoachMetrics();

    @GetMapping("/metrics")
    public ResponseEntity<CoachMetrics.Snapshot> metrics() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(metrics.snapshot());
    }

    public Coach(CatalogStore store, Knowledge knowledge, CoachModel model) {
        this.store = store;
        this.knowledge = knowledge;
        this.model = model;
    }

    static Context resolve(Catalog c,String q,Context previous) {
        var dialogue=CoachDialogue.parse(c,q,previous);
        if (dialogue!=null) return dialogue.context();
        return previous==null?new Context(null,null,null):previous;
    }

    private static void event(OutputStream out, String type, Object value) throws IOException {
        out.write(("event: "+type+"\ndata: "+JSON.writeValueAsString(value)+"\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    @PostMapping(produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> ask(@RequestBody Question input,HttpServletRequest request) {
        boolean cloud=request.getHeader("X-RiftMind-Cloud")!=null;
        if (cloud) DeepSeek.checkOrigin(request);
        return ask(input,cloud,cloud && "1".equals(request.getHeader("X-RiftMind-Synthesize")));
    }

    ResponseEntity<StreamingResponseBody> ask(Question input,boolean cloud) {
        return ask(input,cloud,false);
    }

    ResponseEntity<StreamingResponseBody> ask(Question input,boolean cloud,boolean synthesize) {
        if (input.question()==null || input.question().length()>120 || Knowledge.normalize(input.question()).isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请输入 1 至 120 字");
        String q = Knowledge.normalize(input.question());
        Catalog c = store.current();
        var previous=input.context();
        CoachDialogue.validate(c,previous);
        var roles=CoachSemantics.roles(q,Knowledge.mentions(c,q));
        if (roles.ids().size()>3) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean unsupported=q.matches(".*(胜率|登场率|实时战绩|最新版本|实时排位|禁用率).*");
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore()).body(out -> {
            var run=new CoachMetrics.Run();
            String outcome="中断";
            try {
                try {
                    var evidence=new ArrayList<Doc>();
                    if (unsupported) {
                        event(out,"context",previous==null?new Context(null,null,null):previous);
                        event(out,"notice","当前只有 "+Knowledge.PATCH+" 版攻略，没有实时排位或版本数据。");
                    } else {
                        respond(c,roles,previous,q,out,run,cloud ? model : null,evidence);
                    }
                    if (cloud && synthesize && model!=null && model.enabled() && !evidence.isEmpty()) {
                        if (evidence.size()>4 || run.steps.stream().anyMatch(step->step.hits()==0)) {
                            event(out,"notice","依据不完整或超过四条，仅展示本地结果。");
                        } else {
                            out.flush();
                            var answer=model.synthesize(q,evidence);
                            if (answer!=null) event(out,"summary",answer);
                            else event(out,"notice","云端回答不可用或引用不完整，已保留本地结果。");
                        }
                    }
                    outcome=run.steps.stream().anyMatch(s->s.hits()>0) ? "已回答" : "仅提示";
                } catch (RuntimeException ex) {
                    outcome="失败";
                }
                var trace=run.finish(outcome);
                event(out,"trace",trace);
                if ("失败".equals(outcome)) event(out,"failure","攻略服务暂时不可用，请稍后重试。");
                else event(out,"done",true);
                metrics.record(trace);
            } catch (IOException disconnect) {
                metrics.record(run.finish("中断"));
                throw disconnect;
            }
        });
    }

    private void respond(Catalog c, CoachSemantics.Roles roles, Context previous, String q, OutputStream out, CoachMetrics.Run run,CoachModel planner,List<Doc> evidence) throws IOException {

        long planStart=System.nanoTime();
        boolean triple=roles.ids().size()==3;
        CoachSemantics parsed=null;
        boolean clearComparison=CoachComparison.difficulty(q) && roles.self()!=null && roles.jungle()==null;
        boolean attempted=triple && !clearComparison && planner!=null && planner.enabled();
        if (attempted) {
            var heroes=new LinkedHashMap<String,String>();
            for (String id:roles.ids()) heroes.put(id,c.hero(id).name());
            parsed=planner.interpret(q,heroes);
            if (parsed!=null && !parsed.valid(c,roles,q)) parsed=null;
        }
        var dialogue=CoachDialogue.parse(c,q,previous,roles,parsed);
        run.planMs=CoachMetrics.elapsed(planStart);
        String source=parsed!=null?"DeepSeek + 角色校验":attempted?"DeepSeek 未采纳 · 规则兜底":"结构化角色解析";
        if (dialogue==null) {
            run.planner=source;
            event(out,"context",previous==null?new Context(null,null,null):previous);
            event(out,"notice","请注明你玩谁、对线谁，以及敌方打野或要比较的两位对手。");
            return;
        }
        Context ctx=dialogue.context();
        if (dialogue.comparison()!=null) {
            var comparison=dialogue.comparison().refine(q,planner,run);
            if (triple) run.planner=source;
            event(out,"context",ctx);
            if (comparison.clarification()!=null) {
                event(out,"notice",comparison.clarification());
                return;
            }
            var searches=comparison.lookups(c);
            String title=comparison.dimension()+"对比";
            event(out,"plan",new CoachPlan(run.planner,searches.stream().map(x->x.label()+" · "+comparison.dimension()).toList(),List.of()));
            event(out,"tool",title);
            event(out,"query",new CoachQuery(title,CoachQuery.Format.COMPARE,
                String.join(" / ",searches.stream().map(CoachComparison.Lookup::query).toList()),comparison.pair()));
            var result=comparison.retrieve(c,new CoachTools(knowledge,c),run);
            evidence.addAll(result.docs());
            event(out,"sources",result.docs());
            event(out,"retrieval",result.retrieval());
            event(out,"extract",result.answer());
            event(out,"mode","攻略对比");
            return;
        }
        boolean gank=dialogue.gank();
        if (ctx.ally()==null && ctx.enemy()==null && ctx.jungle()==null) {
            event(out,"context",ctx);
            event(out,"notice","请告诉我英雄名字，例如「我用纳尔打青钢影，三级怎么换血？」");
            return;
        }
        CoachQuery.Understanding understanding;
        if (triple) {
            var tasks=CoachPlan.build(q,ctx,gank,List.of(),true);
            var structured=new CoachPlan(source,tasks.steps(),tasks.skipped());
            understanding=new CoachQuery.Understanding(structured,Map.of(),List.of(),ctx);
        } else {
            understanding=CoachQuery.understand(c,ctx,q,gank,planner,previous);
        }
        ctx=understanding.context();
        event(out,"context",ctx);
        String ally=ctx.ally(), enemy=ctx.enemy(), jungle=ctx.jungle();
        boolean pair = ally!=null && enemy!=null;
        if (ally==null && !(gank && jungle!=null) && !understanding.plan().steps().contains("反选")) {
            event(out,"notice",enemy!=null?"请先告诉我你玩的是哪位英雄。":"请告诉我英雄名字，例如「我用纳尔打青钢影，三级怎么换血？」");
            return;
        }
        if (gank && jungle==null) event(out,"notice","还不知道敌方打野，请补充英雄名，例如「盲僧来抓呢？」");
        var plan=understanding.plan();
        run.planMs=CoachMetrics.elapsed(planStart);
        run.planner=plan.mode();
        event(out,"plan",plan);
        if (!plan.skipped().isEmpty())
            event(out,"notice","每轮最多查询四项，请继续追问："+String.join("、",plan.skipped())+"。");
        var scope = new CoachTools(knowledge,c);
        for (String step : plan.steps()) {
            String[] parts = step.split(" · ",2);
            String tool = parts[0];
            String stage = parts.length==2 ? parts[1] : "";
            boolean versus = tool.equals("对线");
            if (versus && !pair) {
                event(out,"notice","请补充对手，例如「对面青钢影」。");
                continue;
            }
            var query=CoachQuery.rewrite(c,ctx,understanding,q,tool,stage);
            String subject=query.heroes().get(0);
            if (query.format()==CoachQuery.Format.EXPLAIN && query.heroes().size()<2) {
                event(out,"notice","请补充对手，例如「蒙多为什么怕格温？」");
                continue;
            }
            event(out,"tool",step);
            event(out,"query",query);
            long lookupStart=System.nanoTime();
            Knowledge.Result found;
            try {
                found=scope.lookup(tool,query.rewritten(),query.heroes());
            } catch (RuntimeException ex) {
                run.steps.add(new CoachMetrics.Step(step,CoachMetrics.elapsed(lookupStart),"失败",-1,0,"未选答"));
                throw ex;
            }
            long lookupMs=CoachMetrics.elapsed(lookupStart);
            var docs = found.hits().stream().filter(d -> subject.equals(d.hero()))
                .filter(d -> query.heroes().size()==1 || query.heroes().subList(1,query.heroes().size()).contains(d.other())).toList();
            if (docs.isEmpty()) {
                run.steps.add(new CoachMetrics.Step(step,lookupMs,found.mode(),0,0,"未选答"));
                event(out,"notice",query.format()==CoachQuery.Format.EXPLAIN ? "未收录这组英雄的克制原因，暂时无法解释。" :
                    versus ? "还没有这组对局的专属攻略，可以问我方的通用打法、出装或连招。" : "暂未收录这项攻略。");
                continue;
            }
            if (versus && !stage.isEmpty()) {
                String suffix = "/" + CoachPlan.STAGES.indexOf(stage);
                docs = docs.stream().filter(d -> d.id().endsWith(suffix)).toList();
            }
            if (docs.isEmpty()) {
                run.steps.add(new CoachMetrics.Step(step,lookupMs,found.mode(),0,0,"未选答"));
                event(out,"notice","没有收录这个对线阶段。");
                continue;
            }
            if (versus && stage.isEmpty())
                docs=docs.stream().sorted(Comparator.comparing(Doc::id)).toList();
            int position=run.steps.size();
            run.steps.add(new CoachMetrics.Step(step,lookupMs,found.mode(),docs.size(),0,"未选答"));
            event(out,"sources",docs);
            event(out,"retrieval",found.mode());
            List<String> choices=docs.stream().map(d -> d.title()+"\n"+d.text()).toList();
            long answerStart=System.nanoTime();
            // A list question needs all matching guides, not a model-selected excerpt.
            if (choices.size()>1 && query.format()==CoachQuery.Format.LIST) {
                evidence.addAll(docs);
                event(out,"extract",String.join("\n\n",choices));
                run.steps.set(position,new CoachMetrics.Step(step,lookupMs,found.mode(),docs.size(),
                    CoachMetrics.elapsed(answerStart),"规则汇总"));
                event(out,"mode","攻略原文 · 多条汇总");
                continue;
            }
            evidence.add(docs.get(0));
            event(out,"extract",choices.get(0));
            run.steps.set(position,new CoachMetrics.Step(step,lookupMs,found.mode(),docs.size(),
                CoachMetrics.elapsed(answerStart),"原文"));
            event(out,"mode","攻略原文");
        }
    }
}
