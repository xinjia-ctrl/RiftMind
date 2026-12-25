package riftmind;

import java.io.*;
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

    public Coach(CatalogStore store, Knowledge knowledge, CoachModel model) {
        this.store = store;
        this.knowledge = knowledge;
        this.model = model;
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
        if (ids.size()>2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请注明敌方打野");
        if (ids.size()==2) {
            a = ids.get(0);
            b = ids.get(1);
            if (!gank) j = null;
        } else if (ids.size()==1) {
            String h = ids.get(0);
            if (a!=null && !h.equals(a) && (q.startsWith("对面") || q.startsWith("对手") || q.startsWith("换成"))) {
                b = h;
            } else if (!h.equals(a) || q.contains("克制") || q.contains("禁用")) {
                a = h;
                b = null;
                if (!gank) j = null;
            }
        } else if (!jungleOnly && (q.contains("换边") || q.contains("反过来")) && b != null) {
            String tmp = a; a = b; b = tmp;
        }
        if (j!=null && (j.equals(a) || j.equals(b))) j=null;
        return new Context(a,b,j);
    }

    private static void event(OutputStream out, String type, Object value) throws IOException {
        out.write(("event: "+type+"\ndata: "+JSON.writeValueAsString(value)+"\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    @PostMapping(produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> ask(@RequestBody Question input) {
        if (input.question()==null || input.question().length()>120 || Knowledge.normalize(input.question()).isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请输入 1 至 120 字");
        String q = Knowledge.normalize(input.question());
        Catalog c = store.current();
        Context ctx = resolve(c,q,input.context());
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore()).body(out -> {
            event(out,"context",ctx);
            try {
                respond(c,ctx,input.question(),q,out);
                event(out,"done",true);
            } catch (RuntimeException ex) {
                event(out,"failure","攻略服务暂时不可用，请稍后重试。");
            }
        });
    }

    private void respond(Catalog c, Context ctx, String question, String q, OutputStream out) throws IOException {
        String ally=ctx.ally(), enemy=ctx.enemy(), jungle=ctx.jungle();
        if (q.matches(".*(胜率|登场率|实时战绩|最新版本|实时排位|禁用率).*")) {
            event(out,"notice","当前只有 "+Knowledge.PATCH+" 版攻略，没有实时排位或版本数据。");
            return;
        }
        boolean gank = GANK.matcher(q).find();
        boolean pair = ally!=null && enemy!=null;
        if (ally==null && !(gank && jungle!=null)) {
            event(out,"notice","请告诉我英雄名字，例如「我用纳尔打青钢影，三级怎么换血？」");
            return;
        }
        if (gank && jungle==null) event(out,"notice","还不知道敌方打野，请补充英雄名，例如「盲僧来抓呢？」");
        var plan = CoachPlan.build(q,ctx,gank,model.plan(question,CoachPlan.options(ctx)));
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
            String subject = tool.equals("防抓") ? jungle : ally;
            String query = c.hero(subject).name()+(versus ? "打"+c.hero(enemy).name() : "")+tool;
            if (versus) query+=stage;
            event(out,"tool",step);
            var found = scope.lookup(tool,query+" "+question,
                versus ? List.of(subject,enemy) : List.of(subject));
            var docs = found.hits().stream().filter(d -> subject.equals(d.hero()))
                .filter(d -> !versus || enemy.equals(d.other())).toList();
            if (docs.isEmpty()) {
                event(out,"notice",versus ? "还没有这组对局的专属攻略，可以问我方的通用打法、出装或连招。" : "暂未收录这项攻略。");
                continue;
            }
            if (versus && !stage.isEmpty()) {
                String suffix = "/" + CoachPlan.STAGES.indexOf(stage);
                docs = docs.stream().filter(d -> d.id().endsWith(suffix)).toList();
            }
            if (docs.isEmpty()) {
                event(out,"notice","没有收录这个对线阶段。");
                continue;
            }
            event(out,"sources",docs);
            event(out,"retrieval",found.mode());
            List<String> choices=docs.stream().map(d -> d.title()+"\n"+d.text()).toList();
            boolean generated = model.answer(question,choices,chunk -> event(out,"delta",chunk));
            if (!generated) event(out,"extract",choices.get(0));
            event(out,"mode",generated ? "本地 Qwen · 原文选答" : "规则检索 · 攻略原文");
        }
    }
}
