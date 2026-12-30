package riftmind;

import riftmind.knowledge.Doc;
import riftmind.knowledge.RetrievalPipeline;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import tools.jackson.databind.json.JsonMapper;

/** Optional local rerank endpoint. Only validated candidate indices can affect ordering. */
final class GuideReranker implements RetrievalPipeline.Reranker {
    interface Client { String score(String query,List<String> documents) throws Exception; }
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private final Client client;
    private final Semaphore permits=new Semaphore(2);

    GuideReranker(Client client) { this.client=client; }

    static GuideReranker local(String port) {
        if (port==null || port.isBlank()) return new GuideReranker(null);
        int number=Integer.parseInt(port);
        if (number<1 || number>65535) throw new IllegalArgumentException("RIFTMIND_RERANK_PORT 无效");
        var url=URI.create("http://127.0.0.1:"+number+"/rerank");
        var http=HttpClient.newBuilder().connectTimeout(Duration.ofMillis(250)).build();
        return new GuideReranker((query,documents)->{
            var request=HttpRequest.newBuilder(url).timeout(Duration.ofMillis(900))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(
                    JSON.writeValueAsString(Map.of("query",query,"documents",documents,"top_n",documents.size())))).build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofString());
            return response.statusCode()==200?response.body():"";
        });
    }

    @Override public List<Doc> rank(String query,List<Doc> docs) {
        if (docs.size()<2) return docs;
        var ordered=semantic(query,docs);
        return ordered.stream().sorted(Comparator.comparingInt((Doc d)->CoachEvidence.coverage(query,d)).reversed()).toList();
    }

    private List<Doc> semantic(String query,List<Doc> docs) {
        if (client==null || Thread.currentThread().isInterrupted() || !permits.tryAcquire()) return docs;
        try {
            var rows=JSON.readTree(client.score(query,docs.stream().map(Doc::content).toList())).path("results");
            if (!rows.isArray() || rows.size()!=docs.size()) return docs;
            var scores=new HashMap<Doc,Double>();
            for (var row:rows) {
                var index=row.path("index");
                var score=row.path("relevance_score");
                if (!index.isIntegralNumber() || !index.canConvertToInt() || !score.isNumber()) return docs;
                int i=index.asInt();
                if (i<0 || i>=docs.size() || !Double.isFinite(score.asDouble())
                        || scores.put(docs.get(i),score.asDouble())!=null) return docs;
            }
            return docs.stream().sorted(Comparator.comparingDouble(scores::get).reversed()).toList();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return docs;
        } catch (Exception unavailable) { return docs; }
        finally { permits.release(); }
    }
}
