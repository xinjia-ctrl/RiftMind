package riftmind;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static riftmind.ReviewJobs.*;

final class ReviewJobsTest {
    private static Submit task(String question) {
        return new Submit(UUID.randomUUID(),new ReviewAgent.Query("snapshot",question));
    }
    static Page await(ReviewJobs jobs,Submit task,String expected) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(System.nanoTime()<end){
            var page=jobs.read(new Cursor(task.id(),0),false);
            if(page.state().equals(expected)) return page;
            Thread.sleep(5);
        }
        throw new AssertionError("未进入 "+expected);
    }
    private static void status(int status,Runnable call) {
        assertEquals(status,assertThrows(ResponseStatusException.class,call::run).getStatusCode().value());
    }
    private static void lostLease(boolean disconnected) throws Exception {
        var entered=new CountDownLatch(1);
        var interrupted=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var lateWriteRejected=new CountDownLatch(1);
        var next=new CountDownLatch(1);
        var claims=new AtomicInteger();
        var renewals=new AtomicInteger();
        var writes=new AtomicInteger();
        var query=ReviewRedis.JSON.writeValueAsString(task("慢请求").query());
        DistributedReviews.Transitions redis=(op,id,token,input,extra)->switch(op) {
            case "claim" -> List.of("job-"+claims.incrementAndGet(),query);
            case "renew" -> {
                renewals.incrementAndGet();
                if (disconnected) throw new IllegalStateException("连接中断");
                yield List.of();
            }
            case "emit" -> { writes.incrementAndGet(); yield List.of("ok"); }
            default -> throw new AssertionError(op);
        };
        try (var queue=new DistributedReviews(redis,(request,out)->{
            if (entered.getCount()==0) {
                out.emit("done","第二个任务");
                next.countDown();
                return;
            }
            entered.countDown();
            try { release.await(); }
            catch (InterruptedException slowClient) {
                interrupted.countDown();
                try { release.await(5,TimeUnit.SECONDS); }
                catch (InterruptedException shutdown) { return; }
            }
            assertThrows(java.io.InterruptedIOException.class,()->out.emit("done","过期结果"));
            lateWriteRejected.countDown();
        })) {
            queue.tick();
            assertTrue(entered.await(2,TimeUnit.SECONDS));
            queue.tick();
            assertTrue(interrupted.await(2,TimeUnit.SECONDS));
            queue.tick();
            assertEquals(1,claims.get(),"旧线程未退出时不应领取新任务");
            assertEquals(1,renewals.get(),"失效任务不能再次续期");
            release.countDown();
            assertTrue(lateWriteRejected.await(2,TimeUnit.SECONDS));
            assertEquals(0,writes.get());
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while (claims.get()==1 && System.nanoTime()<end) {
                queue.tick();
                Thread.sleep(2);
            }
            assertTrue(next.await(2,TimeUnit.SECONDS));
            assertEquals(2,claims.get());
            assertEquals(1,writes.get());
        } finally { release.countDown(); }
    }

    static void run() throws Exception {
        lostLease(false);
        lostLease(true);
        var calls=new AtomicInteger();
        var started=new CountDownLatch(1);
        var gate=new CountDownLatch(1);
        var jobsQueue=new LocalReviewQueue((query,out)->{
            calls.incrementAndGet();
            var facts=new ArrayList<>(List.of("第一步"));
            out.emit("facts",facts);
            facts.add("不能改写历史");
            started.countDown();
            try { gate.await(); } catch(InterruptedException ex) { return; }
            out.emit("done","完成");
        });
        var jobs=new ReviewJobs(jobsQueue,30000);
        try {
            var first=task("第一场");
            jobs.enqueue(first);
            assertTrue(started.await(3,TimeUnit.SECONDS));
            var partial=jobs.enqueue(first);
            assertEquals("running",partial.state());
            assertEquals(1,partial.next());
            assertFalse(partial.toString().contains("不能改写历史"));
            status(409,()->jobs.enqueue(new Submit(first.id(),task("其他内容").query())));
            status(400,()->jobs.read(new Cursor(first.id(),2),false));
            status(404,()->jobs.read(new Cursor(UUID.randomUUID(),0),false));
            var second=task("排队取消");
            assertEquals("queued",jobs.enqueue(second).state());
            var third=task("第三场");
            jobs.enqueue(third);
            var fourth=task("第四场");
            jobs.enqueue(fourth);
            status(429,()->jobs.enqueue(task("第五场")));
            var cancel=new Cursor(second.id(),0);
            assertEquals("cancelled",jobs.read(cancel,true).state());
            assertEquals(1,jobs.read(cancel,true).events().size());
            gate.countDown();
            await(jobs,fourth,"done");
            var rest=jobs.read(new Cursor(first.id(),partial.next()),false);
            assertEquals(List.of("done"),rest.events().stream().map(Event::type).toList());
            assertEquals("done",jobs.enqueue(first).state());
            assertEquals(0,jobs.read(new Cursor(first.id(),rest.next()),false).events().size());
            assertEquals("cancelled",jobs.enqueue(second).state());
            assertEquals(3,calls.get());
        } finally { jobsQueue.close(); }
        var interrupted=new CountDownLatch(1);
        var slowQueue=new LocalReviewQueue((query,out)->{
            try { new CountDownLatch(1).await(); }
            catch(InterruptedException ex) { interrupted.countDown(); }
            out.emit("done","迟到的结果");
        });
        var slow=new ReviewJobs(slowQueue,300);
        try {
            var task=task("超时");
            slow.enqueue(task);
            var result=await(slow,task,"timeout");
            assertTrue(interrupted.await(2,TimeUnit.SECONDS));
            assertEquals("error",result.events().get(result.events().size()-1).type());
            assertEquals(result,slow.enqueue(task));
        } finally { slowQueue.close(); }
        var brokenQueue=new LocalReviewQueue((query,out)->{throw new IllegalStateException("private");});
        var broken=new ReviewJobs(brokenQueue,30000);
        try {
            var task=task("失败");
            broken.enqueue(task);
            assertFalse(await(broken,task,"failed").toString().contains("private"));
        } finally { brokenQueue.close(); }
    }
}
