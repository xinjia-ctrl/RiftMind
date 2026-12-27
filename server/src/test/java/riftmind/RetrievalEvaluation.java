package riftmind;

import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.mock.env.MockEnvironment;

public class RetrievalEvaluation {
    public static void main(String[] args) throws Exception {
        var env=new MockEnvironment();
        var store=new CatalogStore(env);
        var kb=new Knowledge(store,new BattleCards(store),new VectorIndex(env));
        checkFusion(store,env);
        checkQueryVectors();
        int n=0,first=0,top3=0;
        double rr=0;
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
            else System.out.println(parts[0]+" rank="+rank+" "+hits.stream().map(Knowledge.Doc::id).limit(3).toList());
            if (rank>0 && rank<=3) top3++;
        }
        System.out.printf("keyword n=%d top1=%d top3=%d MRR@6=%.4f%n",n,first,top3,rr/n);
        assertTrue(n>=32 && first>=30 && top3==n);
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

    private static void checkFusion(CatalogStore store,MockEnvironment env) throws Exception {
        var calls=new AtomicInteger();
        var stub=new VectorIndex(env) {
            @Override List<String> search(List<Knowledge.Doc> all,List<Knowledge.Doc> allowed,String q) {
                calls.incrementAndGet();
                assertTrue(allowed.stream().allMatch(d->d.hero().equals("Gnar") && "Camille".equals(d.other())));
                return List.of("Gnar/vs/Camille/0","Gnar/vs/Camille/2");
            }
        };
        var kb=new Knowledge(store,new BattleCards(store),stub);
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
