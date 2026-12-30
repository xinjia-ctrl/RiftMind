package riftmind.knowledge;

import java.util.*;
import riftmind.knowledge.RetrievalChannels.Rankings;

/** One run owns its scores and explanations. Only the ordered processors are shared. */
public final class RetrievalPipeline {
    @FunctionalInterface
    public interface Reranker { List<Doc> rank(String query,List<Doc> candidates); }

    public record Result(List<Doc> hits,Map<String,Rank> ranks) {}

    @FunctionalInterface
    private interface Processor { void apply(RetrievalPipeline run); }
    private static final List<Processor> STEPS=List.of(
        RetrievalPipeline::combineRanks,
        RetrievalPipeline::boostIntent,
        RetrievalPipeline::filterCandidates,
        RetrievalPipeline::selectTopHits
    );

    private final Rankings rankings;
    private final String query;
    private final int heroCount;
    private final Map<String,Double> scores=new HashMap<>();
    private final Map<String,String> reasons=new HashMap<>();
    private List<Doc> candidates;

    private RetrievalPipeline(List<Doc> candidates,Rankings rankings,String query,int heroCount) {
        this.candidates=candidates;
        this.rankings=rankings;
        this.query=query;
        this.heroCount=heroCount;
    }

    public static Result process(List<Doc> candidates,Rankings rankings,String normalizedQuery,int heroCount) {
        return process(candidates,rankings,normalizedQuery,heroCount,null);
    }

    public static Result process(List<Doc> candidates,Rankings rankings,String normalizedQuery,int heroCount,Reranker reranker) {
        var run=new RetrievalPipeline(candidates,rankings,normalizedQuery,heroCount);
        for (var step:STEPS) step.apply(run);
        if (reranker!=null) {
            // Keep explicit stage and topic matches above generic fallback guides.
            var ordered=reranker.rank(normalizedQuery,run.candidates);
            // A reranker may only permute the original documents, never replace their content.
            if (ordered!=null && !ordered.equals(run.candidates) && ordered.size()==run.candidates.size()
                    && new HashSet<>(ordered).equals(new HashSet<>(run.candidates))) {
                run.candidates=ordered.stream()
                    .sorted(Comparator.comparingDouble((Doc d)->GuideRanking.boost(d,normalizedQuery,heroCount>=2).weight()).reversed())
                    .toList();
            }
        }
        run.candidates=run.candidates.stream().limit(6).toList();
        return run.explain();
    }

    private void combineRanks() {
        fuse(scores,rankings.keyword());
        fuse(scores,rankings.vector());
    }

    public static void fuse(Map<String,Double> scores,List<String> ranking) {
        for (int i=0;i<ranking.size();i++) scores.merge(ranking.get(i),1.0/(60+i+1),Double::sum);
    }

    private void boostIntent() {
        for (Doc doc:candidates) {
            var boost=GuideRanking.boost(doc,query,heroCount>=2);
            if (boost.weight()==0) continue;
            reasons.put(doc.id(),boost.reason());
            scores.merge(doc.id(),boost.weight(),Double::sum);
        }
    }

    private void filterCandidates() {
        // A named hero permits unscored guides as a fallback within the original scope.
        if (heroCount==0) candidates=candidates.stream().filter(d->scores.containsKey(d.id())).toList();
    }

    private void selectTopHits() {
        // Stable sort preserves catalog order for ties.
        candidates=candidates.stream()
            .sorted(Comparator.comparingDouble((Doc d)->scores.getOrDefault(d.id(),0.0)).reversed())
            .limit(12).toList();
    }

    private Result explain() {
        var ranks=new LinkedHashMap<String,Rank>();
        for (var hit:candidates) {
            var id=hit.id();
            ranks.put(id,new Rank(position(rankings.keyword(),id),position(rankings.vector(),id),
                reasons.getOrDefault(id,scores.containsKey(id)?"":"英雄筛选")));
        }
        return new Result(candidates,ranks);
    }

    private static Integer position(List<String> ids,String id) {
        int index=ids.indexOf(id);
        return index<0?null:index+1;
    }
}
