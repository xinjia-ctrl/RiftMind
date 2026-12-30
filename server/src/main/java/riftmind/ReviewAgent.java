package riftmind;

import riftmind.review.EventSink;
import riftmind.review.ReviewExecution;

import riftmind.access.DailyQuota;

import java.io.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Coordinates the ordered stages of one review. */
@Service
public class ReviewAgent {
    public record Query(String snapshot,String question,Memory memory,Boolean react,
                        ReviewMemory.Training training,ReviewMemory.Previous previous,UUID owner) {
        public Query(String snapshot,String question,Memory memory,Boolean react,
                     ReviewMemory.Training training,ReviewMemory.Previous previous) {
            this(snapshot,question,memory,react,training,previous,null);
        }
        Query forOwner(UUID id) { return new Query(snapshot,question,memory,react,training,previous,id); }
        Query(String snapshot,String question,Memory memory,Boolean react) { this(snapshot,question,memory,react,null,null); }
        Query(String snapshot,String question,Memory memory) { this(snapshot,question,memory,false); }
        Query(String snapshot,String question) { this(snapshot,question,null); }
    }
    public record Memory(String champion,String role,int games,int early,int compared,Integer gap,ReviewMemory.Windows windows) {
        Memory(String champion,String role,int games,int early,int compared,Integer gap) {
            this(champion,role,games,early,compared,gap,null);
        }
        boolean frequentEarly() { return windows!=null?windows.recentEarly()>=2:games>=3 && early*2>=games; }
        boolean valid() {
            return champion!=null && champion.length()<=40 && role!=null && ReviewSelection.ROLES.containsKey(role)
                && games>=1 && games<=10 && early>=0 && early<=games && compared>=0 && compared<=games
                && (compared==0)==(gap==null) && (gap==null || gap>=-100000 && gap<=100000)
                && (windows==null || windows.valid(games,early,compared));
        }
    }
    record Observation(boolean early,Integer gap,long multi,Integer csDiff,int objectives,int secured,boolean exposed) {}
    record Row(int number,String hero,boolean win,int deaths,String timeline,Observation sample) {}
    record Report(String comparison,List<Row> rows,String caution,String coverage,List<TacticalReview.Check> checks) {}
    record Progress(String role,String detail) {}

    private final ReviewPlanner planner;
    private final RiotHistory riot;
    private final CatalogStore store;
    private final Knowledge knowledge;
    private final DeepSeek model;
    private final ReviewMetrics metrics;

    ReviewMetrics.Snapshot metrics() { return metrics.snapshot(); }
    ReviewMetrics.Snapshot evaluate() { return metrics.evaluate(); }

    private final ReviewExecution execution;

    public ReviewAgent(RiotHistory riot,CatalogStore store,Knowledge knowledge,DeepSeek model) {
        this(riot,store,knowledge,model,new ReviewMetrics());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ReviewAgent(RiotHistory riot,CatalogStore store,Knowledge knowledge,DeepSeek model,
                       ReviewMetrics metrics) {
        this.metrics=metrics;
        this.execution=new ReviewExecution(metrics);
        this.riot=riot;
        this.store=store;
        this.knowledge=knowledge;
        this.model=model;
        this.planner=new ReviewPlanner(model);
    }

    void run(Query query,EventSink out) throws IOException {
        execution.direct(Boolean.TRUE.equals(query.react()),out,session->execute(query,session));
    }

    static void validate(Query query) {
        if (query.snapshot()==null || query.snapshot().length()>64 || query.question()==null ||
                query.question().isBlank() || query.question().length()>120)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    void queued(Query query,EventSink out) throws IOException {
        try (var scope=DailyQuota.bind(query.owner())) {
            execution.queued(Boolean.TRUE.equals(query.react()),out,session->execute(query,session));
        }
    }

    private void execute(Query query,ReviewExecution.Session out) throws IOException {
        var selection=ReviewSelection.select(query,riot,store,out);
        if (selection.isEmpty()) return;
        var sample=selection.get();

        var plan=planner.plan(sample,out);
        if (plan.isEmpty()) return;
        var evidence=new ReviewEvidence(riot,knowledge,sample,plan.get().comparing(),out);
        var tools=evidence.tools();
        var facts=new ArrayList<>(sample.facts());
        if (!planner.execute(plan.get(),tools,sample.question(),facts,out)) return;

        var findings=evidence.finish(tools);
        ReviewTraining.recommend(model,sample,findings,facts,out);
    }
}
