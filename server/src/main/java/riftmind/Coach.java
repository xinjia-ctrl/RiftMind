package riftmind;

import java.io.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.json.JsonMapper;
import riftmind.Knowledge.Doc;

@RestController
@RequestMapping("/api/v1/coach")
public class Coach {
    public record Context(String ally, String enemy, String jungle) {}
    public record Question(String question, Context context) {}
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern GANK = Pattern.compile("防抓|来抓|抓我|打野|绕后|gank");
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

    static boolean enemyPick(String q) {
        return q.matches(".*(对面|对方|敌方|对手)(上单)?(先|已经)?(选|锁|拿|掏|pick).*");
    }

    static boolean opponentChange(String q) {
        return q.matches(".*(对面|对方|敌方|对手)(上单)?(换成|换了|换做|换作|改选|改成|改玩|改拿).*")
            || q.matches("^(那|如果|假如|要是)*(换成|换做|换作).*");
    }

    static boolean counterRequest(String q) {
        return q.matches(".*(谁克制|谁好打|反选|我(该|能)?(拿|选)(谁|啥|什么)|用谁打|选一个|优先选|选谁).*");
    }

    static Context resolve(Catalog c, String q, Context previous) {
        var ids = new ArrayList<>(Knowledge.mentioned(c,q));
        String a = previous == null ? null : previous.ally();
        String b = previous == null ? null : previous.enemy();
        String j = previous == null ? null : previous.jungle();
        if (a != null) c.hero(a);
        if (b != null) c.hero(b);
        if (j != null) c.hero(j);
        if (ids.size()>3) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean gank = GANK.matcher(q).find();
        boolean jungleOnly = false;
        if (gank && !ids.isEmpty()) {
            String last = ids.get(ids.size()-1);
            if (c.hero(last).roles().contains("2") && (ids.size()!=2 || !q.contains("打") || q.contains("打野"))) {
                j = ids.remove(ids.size()-1);
                jungleOnly = ids.isEmpty();
            }
        }
        if (!gank && CoachQuery.comparing(q) && (ids.size()==3 ||
                (ids.size()==2 && a!=null && !ids.contains(a))))
            return new Context(ids.size()==3?ids.get(0):a,null,null);
        if (!gank && ids.size()==1 && a==null && CoachQuery.explaining(q) && q.indexOf("怕")>=0
                && Knowledge.mentioned(c,q.substring(0,q.indexOf("怕"))).isEmpty())
            return new Context(null,ids.get(0),null);
        if (ids.size()>2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请注明敌方打野");
        if (ids.size()==2) {
            boolean enemyFirst = q.matches("^(对面|对方|敌方|对手).*我.*");
            a = ids.get(enemyFirst ? 1 : 0);
            b = ids.get(enemyFirst ? 0 : 1);
            if (!gank) j = null;
        } else if (ids.size()==1) {
            String h = ids.get(0);
            if (!gank && opponentChange(q) && !h.equals(a))
                return new Context(a,h,h.equals(j)?null:j);
            if (!gank && !CoachQuery.listing(q) && !CoachQuery.explaining(q) && (enemyPick(q) || counterRequest(q))) {
                return new Context(h.equals(a) ? null : a,h,null);
            }
            if (!gank && a==null && b!=null && q.matches("^我(玩|选|拿|用).*") && !h.equals(b))
                return new Context(h,b,j);
            if (a!=null && !h.equals(a) && (CoachQuery.explaining(q) || q.startsWith("对面") || q.startsWith("对手") || q.startsWith("换成"))) {
                b = h;
            } else if (!h.equals(a) || q.contains("克制") || (CoachQuery.listing(q) && !CoachQuery.explaining(q))) {
                a = h;
                b = null;
                if (!gank) j = null;
            }
        } else if (!jungleOnly && (q.contains("换边") || q.contains("反过来")) && b != null) {
            String tmp = a; a = b; b = tmp; j = null;
        }
        if (j!=null && (j.equals(a) || j.equals(b))) j=null;
        return new Context(a,b,j);
    }

    private static void event(OutputStream out, String type, Object value) throws IOException {
        out.write(("event: "+type+"\ndata: "+JSON.writeValueAsString(value)+"\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    @PostMapping(produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> ask(@RequestBody Question input,HttpServletRequest request) {
        boolean cloud=request.getHeader("X-RiftMind-Cloud")!=null;
        if (cloud) DeepSeek.checkOrigin(request);
        return ask(input,cloud);
    }

    ResponseEntity<StreamingResponseBody> ask(Question input,boolean cloud) {
        if (input.question()==null || input.question().length()>120 || Knowledge.normalize(input.question()).isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请输入 1 至 120 字");
        String q = Knowledge.normalize(input.question());
        Catalog c = store.current();
        Context ctx = resolve(c,q,input.context());
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore()).body(out -> {
            var run=new CoachMetrics.Run();
            String outcome="中断";
            try {
                try {
                    respond(c,ctx,input.context(),q,out,run,cloud ? model : null);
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

    private void respond(Catalog c, Context ctx, Context previous, String q, OutputStream out, CoachMetrics.Run run,CoachModel planner) throws IOException {

        if (q.matches(".*(胜率|登场率|实时战绩|最新版本|实时排位|禁用率).*")) {
            event(out,"context",ctx);
            event(out,"notice","当前只有 "+Knowledge.PATCH+" 版攻略，没有实时排位或版本数据。");
            return;
        }
        boolean gank = GANK.matcher(q).find();
        if (ctx.ally()==null && ctx.enemy()==null && ctx.jungle()==null) {
            event(out,"context",ctx);
            event(out,"notice","请告诉我英雄名字，例如「我用纳尔打青钢影，三级怎么换血？」");
            return;
        }
        long planStart=System.nanoTime();
        var understanding=CoachQuery.understand(c,ctx,q,gank,planner,previous);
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
                found=scope.lookup(tool,query.rewritten(),query.format()==CoachQuery.Format.COMPARE
                    ? List.of(subject) : query.heroes());
            } catch (RuntimeException ex) {
                run.steps.add(new CoachMetrics.Step(step,CoachMetrics.elapsed(lookupStart),"失败",-1,0,"未选答"));
                throw ex;
            }
            long lookupMs=CoachMetrics.elapsed(lookupStart);
            var docs = found.hits().stream().filter(d -> subject.equals(d.hero()))
                .filter(d -> query.heroes().size()==1 || query.heroes().subList(1,query.heroes().size()).contains(d.other())).toList();
            if (query.format()==CoachQuery.Format.COMPARE && docs.stream().map(Doc::other).distinct().count()<2)
                event(out,"notice","两位英雄的攻略未收齐，只展示已有依据，无法完整对比。");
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
            int position=run.steps.size();
            run.steps.add(new CoachMetrics.Step(step,lookupMs,found.mode(),docs.size(),0,"未选答"));
            event(out,"sources",docs);
            event(out,"retrieval",found.mode());
            List<String> choices=docs.stream().map(d -> d.title()+"\n"+d.text()).toList();
            long answerStart=System.nanoTime();
            // A list question needs all matching guides, not a model-selected excerpt.
            if (choices.size()>1 && (query.format()==CoachQuery.Format.LIST || query.format()==CoachQuery.Format.COMPARE)) {
                event(out,"extract",String.join("\n\n",choices));
                run.steps.set(position,new CoachMetrics.Step(step,lookupMs,found.mode(),docs.size(),
                    CoachMetrics.elapsed(answerStart),"规则汇总"));
                event(out,"mode","攻略原文 · 多条汇总");
                continue;
            }
            event(out,"extract",choices.get(0));
            run.steps.set(position,new CoachMetrics.Step(step,lookupMs,found.mode(),docs.size(),
                CoachMetrics.elapsed(answerStart),"原文"));
            event(out,"mode","攻略原文");
        }
    }
}
