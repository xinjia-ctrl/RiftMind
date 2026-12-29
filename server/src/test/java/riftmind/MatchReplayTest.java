package riftmind;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class MatchReplayTest {
    record Counts(int total,int eligible,int advised,int grounded,int sameSource) {}

    static Counts replay(Path file) throws Exception {
        var reports=new ArrayList<BackgroundReviews.Report>();
        if (Files.isDirectory(file)) {
            try (var entries=Files.list(file)) {
                for (var path:entries.filter(p->p.getFileName().toString().endsWith(".json")).sorted().toList())
                    reports.addAll(new BackgroundReviewStore(path).load().orElseThrow().reports());
            }
        } else reports.addAll(new BackgroundReviewStore(file).load().orElseThrow().reports());
        var env=new MockEnvironment();
        var seen=new HashSet<String>();
        int advised=0, grounded=0, same=0;
        try (var store=new CatalogStore(env)) {
            var kb=new Knowledge(store,new BattleCards(store),new VectorIndex(env));
            var coach=new ReviewCoach(store,kb);
            for (var previous:reports) {
                var g=previous.game();
                if (g.mapId()!=11 || !g.roster().containsKey(g.player()) || previous.timeline().points().size()<2
                        || !seen.add(g.id())) continue;
                BackgroundReviews.Report current;
                try {
                    current=BackgroundReviews.analyze(g,previous.timeline(),coach);
                } catch (ResponseStatusException ex) {
                    if (ex.getStatusCode().value()==404) continue;
                    throw ex;
                }
                advised++;
                var advice=current.coaching().advice();
                var doc=advice.source();
                if (doc.hero().equals(g.champion()) && !advice.action().isBlank() &&
                    (!doc.kind().equals("对线") || Objects.equals(doc.other(),g.opponent()))) grounded++;
                if (doc.id().equals(previous.coaching().advice().source().id())) same++;
            }
        }
        return new Counts(reports.size(),seen.size(),advised,grounded,same);
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RIFTMIND_REPLAY_FILE",matches=".+")
    void savedMatches() throws Exception {
        var result=replay(Path.of(System.getenv("RIFTMIND_REPLAY_FILE")));
        Files.writeString(Path.of("target/match-eval.tsv"),
            "patch\ttotal\teligible\tadvised\tgrounded\tsame_source\n"+
            String.join("\t",Knowledge.PATCH,""+result.total(),""+result.eligible(),""+result.advised(),
                ""+result.grounded(),""+result.sameSource())+"\n");
        int minimum=Boolean.parseBoolean(System.getenv("RIFTMIND_RELEASE_REPLAY")) ? 50 : 1;
        assertTrue(result.eligible()>=minimum,"有效对局不足 "+minimum+" 场");
        assertEquals(result.eligible(),result.advised(),"部分有效对局没有生成建议");
        assertEquals(result.advised(),result.grounded());
    }
}
