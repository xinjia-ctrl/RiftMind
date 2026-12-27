package riftmind;

import java.io.*;
import java.util.*;
import riftmind.ReviewAgent.*;
import tools.jackson.databind.json.JsonMapper;
import riftmind.ReviewTeam.*;

final class ReviewTraining {
    private static final JsonMapper JSON=JsonMapper.builder().build();

    static int choice(String text,int size) {
        try {
            var node=JSON.readTree(text).path("choice");
            if (node.isIntegralNumber() && node.canConvertToInt()) {
                int i=node.asInt();
                if (i>=1 && i<=size) return i;
            }
        } catch (RuntimeException ignored) { }
        return 0;
    }

    static void recommend(DeepSeek model,ReviewSelection.Sample sample,ReviewEvidence.Findings findings,
                          List<String> evidence,ReviewMetrics.Run trace,EventSink out) throws IOException {
        var previous=sample.query().previous();
        var planMemory=sample.query().training();
        var games=sample.games();
        var numbers=sample.numbers();
        var cards=findings.cards();
        var training=new Training(model);
        out.emit("step","DeepSeek 正在选择练习");
        var task=new TrainingTask(sample.question(),List.copyOf(evidence),findings.report(),cards,
            sample.query().memory(),sample.label());
        var result=trace.measure("训练规划",true,()->training.ask(task));
        if (!result.error().isEmpty()) { out.emit("error",result.error()); return; }
        out.emit("usage",List.of(result.input(),result.output()));
        if (result.fallback()) { trace.fallbacks++; out.emit("step","选择无效，采用本地首项练习"); }
        var exercise=result.exercise();
        if (exercise.citation()!=null) out.emit("citation",exercise.citation());
        out.emit("agent",new Progress(training.getName(),result.count()+" 个候选 · "+
            (result.fallback()?"本地回退 · ":"")+(exercise.citation()==null?"无攻略引用":"引用第"+exercise.citation()+"场攻略")));
        String text=exercise.text();
        if (previous!=null && exercise.citation()!=null && cards.stream().anyMatch(card->
                card.number()==exercise.citation() && (previous.kind().equals("对线")?
                    card.source().contains("/vs/"):card.source().endsWith("/"+previous.kind()))))
            text+=" "+previous.followUp();
        if (planMemory!=null && games.stream().anyMatch(g->planMemory.champion().equals(ReviewSelection.id(g))
                && planMemory.role().equals(g.role()) && (exercise.citation()!=null?
                    exercise.citation().equals(numbers.get(g.id())):games.size()==1)))
            text+=" "+planMemory.checkpoint();
        out.emit("done",text);
        trace.outcome="完成";
    }
}
