package riftmind;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static riftmind.ReviewJobs.*;

public class ReviewRedisTest {
    static Submit task(String q) { return new Submit(UUID.randomUUID(),new ReviewAgent.Query("snapshot",q)); }
    static Page waitFor(DistributedReviews queue,UUID id,String state) throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        while(System.nanoTime()<until) {
            var page=queue.read(new Cursor(id,0),false);
            if (state.equals(page.state())) return page;
            Thread.sleep(30);
        }
        throw new AssertionError(state);
    }
    public static void main(String[] args) throws Exception {
        var env=new MockEnvironment().withProperty("RIFTMIND_REDIS_PORT",args[0])
            .withProperty("RIFTMIND_REDIS_NAMESPACE","test-"+UUID.randomUUID());
        var a=new ReviewRedis(env);
        try {
            var b=new ReviewRedis(env);
            try { check(a,b); }
            finally { b.destroy(); }
        } finally { a.destroy(); }
        env.withProperty("RIFTMIND_REDIS_NAMESPACE","parallel-"+UUID.randomUUID());
        var single=new ReviewRedis(env);
        try {
            env.withProperty("RIFTMIND_REDIS_CONCURRENCY","2");
            var left=new ReviewRedis(env);
            try {
                var right=new ReviewRedis(env);
                try { parallel(left,right,single); }
                finally { right.destroy(); }
            } finally { left.destroy(); }
        } finally { single.destroy(); }
        env.withProperty("RIFTMIND_REDIS_CONCURRENCY","5");
        assertThrows(IllegalArgumentException.class,()->new ReviewRedis(env));
        System.out.println("Redis shared queue tests passed");
    }
    static void parallel(ReviewRedis a,ReviewRedis b,ReviewRedis single) throws Exception {
        var entered=new CountDownLatch(2);
        var release=new CountDownLatch(1);
        Runner blocked=(query,out)->{
            entered.countDown();
            try { release.await(); } catch (InterruptedException ex) { return; }
            out.emit("done","完成");
        };
        var first=task("并行一");
        var second=task("并行二");
        try (var left=new DistributedReviews(a,blocked); var right=new DistributedReviews(b,blocked)) {
            left.submit(first,30000);
            right.submit(first,30000);
            right.submit(second,30000);
            assertTrue(entered.await(6,TimeUnit.SECONDS));
            assertEquals("running",left.read(new Cursor(first.id(),0),false).state());
            assertEquals("running",left.read(new Cursor(second.id(),0),false).state());
            var backlog=List.of(task("等待一"),task("等待二"),task("等待三"));
            for (var item:backlog) left.submit(item,30000);
            assertEquals(429,assertThrows(ResponseStatusException.class,()->right.submit(task("满"),30000)).getStatusCode().value());
            assertTrue(a.transition("claim","","third","10000","").isEmpty());
            assertEquals("503",single.transition("submit",UUID.randomUUID().toString(),"snapshot","{}","30000").get(0));
            assertEquals("cancelled",right.read(new Cursor(first.id(),0),true).state());
            assertTrue(single.transition("claim","","wrong","10000","").isEmpty());
            release.countDown();
            waitFor(left,second.id(),"done");
            for (var item:backlog) waitFor(left,item.id(),"done");
            assertEquals("cancelled",left.read(new Cursor(first.id(),0),false).state());
        } finally { release.countDown(); }

        var gone=UUID.randomUUID().toString();
        var live=UUID.randomUUID().toString();
        for (String id:List.of(gone,live)) a.transition("submit",id,"snapshot","{}","30000");
        assertEquals(gone,a.transition("claim","","old","150","").get(0));
        assertEquals(live,b.transition("claim","","current","10000","").get(0));
        Thread.sleep(250);
        assertEquals("failed",b.transition("read",gone,"","0","").get(1));
        assertTrue(a.transition("emit",gone,"old","{}","done").isEmpty());
        assertEquals(List.of("ok"),b.transition("renew",live,"current","10000",""));
        assertEquals(List.of("ok"),b.transition("emit",live,"current","{}","done"));
        assertEquals("200",single.transition("submit",UUID.randomUUID().toString(),"snapshot","{}","30000").get(0));
    }

    static void check(ReviewRedis a,ReviewRedis b) throws Exception {
        var games=List.of(ReviewAgentTest.game("JP1_123","Gnar",true));
        a.cache("snapshot",games);
        assertEquals(games,b.lookup("snapshot"));
        var calls=new AtomicInteger();
        var gate=new CountDownLatch(1);
        Runner runner=(query,out)->{
            calls.incrementAndGet();
            out.emit("step","检索");
            try { gate.await(); } catch(InterruptedException ex) { return; }
            out.emit("done","结果");
        };
        var first=task("复盘");
        var second=task("第二场");
        try(var one=new DistributedReviews(a,runner);var two=new DistributedReviews(b,runner)) {
            one.submit(first,30000);
            two.submit(first,30000);
            waitFor(two,first.id(),"running");
            var changed=new Submit(first.id(),second.query());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->two.submit(changed,30000)).getStatusCode().value());
            one.submit(second,30000);
            var cancelled=task("取消");
            two.submit(cancelled,30000);
            var expired=task("超时");
            one.submit(expired,100);
            assertEquals(429,assertThrows(ResponseStatusException.class,()->one.submit(task("满"),30000)).getStatusCode().value());
            assertEquals("cancelled",two.read(new Cursor(cancelled.id(),0),true).state());
            waitFor(one,expired.id(),"timeout");
            assertEquals(1,calls.get());
            gate.countDown();
            var page=waitFor(two,first.id(),"done");
            assertEquals(2,page.next());
            assertEquals(List.of(new Event("done","结果")),one.read(new Cursor(first.id(),1),false).events());
            waitFor(two,second.id(),"done");
            assertEquals(2,calls.get());
        }
        var entered=new CountDownLatch(1);
        var stopped=new CountDownLatch(1);
        try(var consumer=new DistributedReviews(a,(query,out)->{
            entered.countDown();
            try { new CountDownLatch(1).await(); }
            catch(InterruptedException ex) { stopped.countDown(); }
            out.emit("done","不可覆盖取消状态");
        })) {
            var task=task("运行时取消");
            consumer.submit(task,30000);
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            b.transition("cancel",task.id().toString(),"","0","");
            assertTrue(stopped.await(4,TimeUnit.SECONDS));
            var result=consumer.read(new Cursor(task.id(),0),false);
            assertEquals("cancelled",result.state());
            assertEquals(1,result.next());
        }
        var heartbeat=task("续期阈值");
        String id=heartbeat.id().toString();
        a.transition("submit",id,"snapshot",ReviewRedis.JSON.writeValueAsString(heartbeat.query()),"30000");
        assertEquals(id,a.transition("claim","","holder","10000","").get(0));
        assertEquals(List.of("ok"),a.transition("renew",id,"holder","10000",""));
        assertTrue(b.transition("renew",id,"other","10000","").isEmpty());
        // A longer requested lease puts the current TTL below threshold without sleeping.
        assertEquals(List.of("extended"),a.transition("renew",id,"holder","20000",""));
        assertEquals(List.of("ok"),a.transition("renew",id,"holder","20000",""));
        b.transition("cancel",id,"","0","");
        assertTrue(a.transition("renew",id,"holder","20000","").isEmpty());

        var pending=task("重启前排队");
        var abandoned=task("执行节点失联");
        for(var task:List.of(abandoned,pending))
            a.transition("submit",task.id().toString(),"snapshot",ReviewRedis.JSON.writeValueAsString(task.query()),"30000");
        assertEquals(abandoned.id().toString(),a.transition("claim","","dead","150","").get(0));
        assertTrue(b.transition("emit",abandoned.id().toString(),"wrong","{}","done").isEmpty());
        Thread.sleep(250);
        try(var replacement=new DistributedReviews(b,runner)) {
            waitFor(replacement,abandoned.id(),"failed");
            waitFor(replacement,pending.id(),"done");
            assertEquals("done",replacement.submit(first,30000).state());
            assertEquals(3,calls.get());
            assertTrue(a.transition("emit",abandoned.id().toString(),"dead","{}","done").isEmpty());
        }
    }
}
