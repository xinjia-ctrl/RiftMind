package riftmind;

import riftmind.knowledge.Doc;
import riftmind.knowledge.Rank;
import riftmind.knowledge.RetrievalChannels;
import riftmind.knowledge.RetrievalPipeline;

import riftmind.knowledge.QueryVectors;

import java.nio.file.*;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.mock.env.MockEnvironment;

public class RetrievalEvaluation {
    public static void main(String[] args) throws Exception {
        var env=new MockEnvironment();
        var store=new CatalogStore(env);
        var kb=new Knowledge(store,new BattleCards(store),new VectorIndex(env));
        CoachRoutingEvaluation.run(store,kb);
        checkFusion(store,env);
        checkQueryVectors();
        checkChannels();
        checkPipeline();
        checkRerank();
        int n=0,first=0,top3=0;
        double rr=0;
        var byIntent=new TreeMap<String,List<Integer>>();
        var catalogDocs=kb.docs(store.current());
        for (String line:Files.readAllLines(Path.of("../knowledge/cases.tsv"))) {
            var parts=line.split("\t");
            var hits=kb.search(parts[0],Knowledge.PATCH,"",true).hits();
            n++;
            int rank=0;
            for (int i=0;i<hits.size();i++) {
                String id=hits.get(i).id();
                if (parts[1].endsWith("/")?id.startsWith(parts[1]):id.equals(parts[1])) {
                    rank=i+1;
                    rr+=1.0/rank;
                    break;
                }
            }
            if (rank==1) first++;
            else System.out.println(parts[0]+" rank="+rank+" "+hits.stream().map(Doc::id).limit(3).toList());
            if (rank>0 && rank<=3) top3++;
            String target=parts[1];
            String intent=target.contains("/vs/")?"对线":target.contains("/ban/")?"禁用":
                target.contains("/pick/")?"反选":catalogDocs.stream()
                    .filter(doc->target.endsWith("/")?doc.id().startsWith(target):doc.id().equals(target))
                    .map(Doc::kind).findFirst().orElse("其他");
            byIntent.computeIfAbsent(intent,key->new ArrayList<>()).add(rank);
        }
        System.out.printf("keyword n=%d top1=%d top3=%d Recall@6=%d/%d MRR@6=%.4f%n",n,first,top3,
            byIntent.values().stream().mapToInt(rows->(int)rows.stream().filter(rank->rank>0).count()).sum(),n,rr/n);
        double macro=0;
        for (var entry:byIntent.entrySet()) {
            var ranks=entry.getValue();
            long groupTop1=ranks.stream().filter(rank->rank==1).count();
            long groupTop3=ranks.stream().filter(rank->rank>0 && rank<=3).count();
            double groupMrr=ranks.stream().mapToDouble(rank->rank==0?0:1.0/rank).average().orElseThrow();
            macro+=groupMrr;
            System.out.printf("  %s n=%d Top1=%d Top3=%d Recall@6=%d MRR@6=%.4f%n",
                entry.getKey(),ranks.size(),groupTop1,groupTop3,ranks.stream().filter(rank->rank>0).count(),groupMrr);
        }
        System.out.printf("  意图宏平均 MRR@6=%.4f%n",macro/byIntent.size());
        assertTrue(n>=48 && first>=n-2 && top3==n);
    }

    private static void checkQueryVectors() throws Exception {
        var started=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var calls=new AtomicInteger();
        var vectors=new QueryVectors(1,q->{
            calls.incrementAndGet();
            started.countDown();
            assertTrue(release.await(5,TimeUnit.SECONDS));
            return "vector-"+q;
        });
        var pool=Executors.newFixedThreadPool(2);
        try {
            var owner=pool.submit(()->vectors.get("纳尔"));
            assertTrue(started.await(2,TimeUnit.SECONDS));
            assertTrue(vectors.get("兰博").isEmpty());
            var waiter=pool.submit(()->vectors.get("纳尔"));
            assertThrows(TimeoutException.class,()->waiter.get(100,TimeUnit.MILLISECONDS));
            release.countDown();
            assertEquals("vector-纳尔",owner.get(2,TimeUnit.SECONDS).orElseThrow());
            assertEquals(owner.get(),waiter.get(2,TimeUnit.SECONDS));
            assertEquals(owner.get(),vectors.get("纳尔"));
            assertEquals(1,calls.get());
            assertEquals("vector-兰博",vectors.get("兰博").orElseThrow());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }

        var attempts=new AtomicInteger();
        var retry=new QueryVectors(1,q->{
            if (attempts.incrementAndGet()==1) throw new java.io.IOException();
            return "ok";
        });
        assertThrows(java.io.IOException.class,()->retry.get("青钢影"));
        assertEquals("ok",retry.get("青钢影").orElseThrow());
        assertEquals(2,attempts.get());
    }

    private static void checkRerank() {
        var docs=java.util.stream.IntStream.range(0,14)
            .mapToObj(i->new Doc("d"+i,"打法","Gnar",null,"标题","段落"+i)).toList();
        var ranks=new RetrievalChannels.Rankings(List.of("d0"),List.of());
        var reranker=new GuideReranker((query,texts)->{
            assertEquals("问题",query);
            assertEquals(12,texts.size());
            var rows=java.util.stream.IntStream.range(0,texts.size())
                .mapToObj(i->java.util.Map.of("index",i,"relevance_score",i)).toList();
            return tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(java.util.Map.of("results",rows));
        });
        var result=RetrievalPipeline.process(docs,ranks,"问题",1,reranker);
        assertEquals(6,result.hits().size());
        assertEquals("d11",result.hits().get(0).id());
        var pair=docs.subList(0,2);
        var replaced=new Doc("d0","打法","Gnar",null,"标题","替换原文");
        for (var invalid:List.of(List.of(replaced,pair.get(1)),List.of(pair.get(1),pair.get(1)),List.of(pair.get(1)))) {
            assertEquals(pair,RetrievalPipeline.process(pair,ranks,"问题",1,(q,d)->invalid).hits());
        }
        for (String body:List.of("invalid","{}", """
            {"results":[{"index":0,"relevance_score":0},{"index":0,"relevance_score":1}]}
            ""","""
            {"results":[{"index":0,"relevance_score":0},{"index":2,"relevance_score":1}]}
            """)) assertEquals(pair,new GuideReranker((q,d)->body).rank("问题",pair));
        assertEquals(pair,new GuideReranker((q,d)->{throw new java.net.http.HttpTimeoutException("timeout");})
            .rank("问题",pair));
    }

    private static void checkPipeline() {
        var docs=java.util.stream.IntStream.range(0,8)
            .mapToObj(i->new Doc("d"+i,i==7?"团战":"打法","Gnar",null,"","")).toList();
        var ranks=new RetrievalChannels.Rankings(List.of("d5","d3"),List.of("outside","d3"));
        var general=RetrievalPipeline.process(docs,ranks,"开团",0);
        // A boost alone may qualify a guide. A channel cannot inject a document outside the scope.
        assertEquals(List.of(docs.get(7),docs.get(3),docs.get(5)),general.hits());
        assertEquals(new Rank(null,null,"问题类型 · 团战"),general.ranks().get("d7"));
        assertEquals(new Rank(2,2,""),general.ranks().get("d3"));

        var empty=new RetrievalChannels.Rankings(List.of(),List.of());
        var named=RetrievalPipeline.process(docs,empty,"纳尔",1);
        assertEquals(docs.subList(0,6),named.hits());
        assertEquals(named.hits().stream().map(Doc::id).toList(),List.copyOf(named.ranks().keySet()));
        assertEquals(new Rank(null,null,"英雄筛选"),named.ranks().get("d3"));
        assertTrue(RetrievalPipeline.process(docs,empty,"未知",0).hits().isEmpty());
    }

    private static void checkChannels() throws Exception {
        var request=new RetrievalChannels.Request(List.of(),List.of(),"纳尔","纳尔");
        var local=List.of("local");
        var remote=List.of("remote");
        var fallback=new RetrievalChannels.Rankings(local,List.of());
        var both=new CyclicBarrier(2);
        try (var channels=new RetrievalChannels(r->{
            rendezvous(both);
            return local;
        },r->{
            rendezvous(both);
            return remote;
        },1,3000)) {
            assertEquals(new RetrievalChannels.Rankings(local,remote),channels.rank(request,false));
        }
        try (var channels=new RetrievalChannels(r->local,r->{ throw new IllegalStateException(); },1,1000)) {
            assertEquals(fallback,channels.rank(request,false));
        }
        var started=new CountDownLatch(1);
        var cancelled=new CountDownLatch(1);
        var caller=Executors.newSingleThreadExecutor();
        try (var channels=new RetrievalChannels(r->local,r->{
            started.countDown();
            try { new CountDownLatch(1).await(5,TimeUnit.SECONDS); }
            catch (InterruptedException ex) { cancelled.countDown(); Thread.currentThread().interrupt(); }
            return remote;
        },1,500)) {
            var first=caller.submit(()->channels.rank(request,false));
            assertTrue(started.await(2,TimeUnit.SECONDS));
            assertEquals(fallback,channels.rank(request,false));
            assertFalse(first.isDone(),"busy channel should skip without queuing");
            assertEquals(fallback,first.get(2,TimeUnit.SECONDS));
            assertTrue(cancelled.await(1,TimeUnit.SECONDS));
        } finally { caller.shutdownNow(); }
    }

    private static void rendezvous(CyclicBarrier both) {
        try { both.await(2,TimeUnit.SECONDS); }
        catch (Exception ex) { throw new AssertionError("检索通道未并行执行",ex); }
    }

    private static void checkFusion(CatalogStore store,MockEnvironment env) throws Exception {
        var calls=new AtomicInteger();
        var stub=new VectorIndex(env) {
            @Override boolean enabled() { return true; }
            @Override List<String> search(List<Doc> all,List<Doc> allowed,String q) {
                calls.incrementAndGet();
                assertTrue(allowed.stream().allMatch(d->d.hero().equals("Gnar") && "Camille".equals(d.other())));
                return List.of("Gnar/vs/Camille/0","Gnar/vs/Camille/2");
            }
        };
        try (var kb=new Knowledge(store,new BattleCards(store),stub)) {
            String query="纳尔打青钢影六级后";
            var result=kb.search(query,Knowledge.PATCH,"对线",false);
            assertEquals("hybrid",result.mode());
            assertEquals("Gnar/vs/Camille/2",result.hits().get(0).id());
            var rank=result.ranks().get("Gnar/vs/Camille/2");
            assertEquals(1,rank.keyword());
            assertEquals(2,rank.vector());
            assertTrue(rank.reason().contains("六级"));
            var local=kb.search(query,Knowledge.PATCH,"对线",true);
            assertEquals("keyword",local.mode());
            assertTrue(local.ranks().values().stream().allMatch(r->r.vector()==null));
            assertTrue(kb.search(query,"15.1","",false).hits().isEmpty());
            assertTrue(kb.search(query,Knowledge.PATCH,"符文",false).hits().isEmpty());
            assertEquals(1,calls.get());
        }
    }
}
