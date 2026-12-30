package riftmind;

import riftmind.review.EventSink;

import riftmind.review.ReviewJobState;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static riftmind.ReviewJobs.*;
import static riftmind.ReviewRedis.JSON;

/** One local consumer per instance. Redis grants a renewable lease per active task. */
final class DistributedReviews implements ReviewQueue {
    @FunctionalInterface
    interface Transitions {
        List<String> transition(String op,String id,String token,String input,String extra);
    }
    private final Transitions redis;
    private final Runner runner;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor();
    private static final String LEASE="10000";
    private Active active;
    private Future<?> work;

    DistributedReviews(ReviewRedis redis,Runner runner) {
        this(redis::transition,runner);
        clock.scheduleWithFixedDelay(this::tick,0,750,TimeUnit.MILLISECONDS);
    }

    DistributedReviews(Transitions redis,Runner runner) {
        this.redis=redis;
        this.runner=runner;
    }
    @Override public String mode() { return "redis"; }
    @Override public Page submit(Submit request,long deadlineMs) {
        return page("submit",request.id(),request.query().snapshot(),JSON.writeValueAsString(request.query()),Long.toString(deadlineMs));
    }
    @Override public Page read(Cursor cursor,boolean cancel) {
        return page(cancel?"cancel":"read",cursor.id(),"",Integer.toString(cursor.after()),"");
    }
    private Page page(String op,UUID id,String token,String input,String extra) {
        if (id==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try {
            var raw=redis.transition(op,id.toString(),token,input,extra);
            int status=Integer.parseInt(raw.get(0));
            if (status!=200) throw new ResponseStatusException(HttpStatus.valueOf(status));
            var events=raw.stream().skip(3).map(e->JSON.readValue(e,Event.class)).toList();
            String state=raw.get(1);
            ReviewJobState.from(state);
            return new Page(state,Integer.parseInt(raw.get(2)),events);
        } catch (ResponseStatusException e) { throw e; }
        catch (RuntimeException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE); }
    }
    synchronized void tick() {
        if (clock.isShutdown()) return;
        try {
            if (work!=null && !work.isDone()) {
                if (!active.finished && !active.lost && redis.transition("renew",active.id,active.token,LEASE,"").isEmpty()) interrupt();
                return;
            }
            var token=UUID.randomUUID().toString();
            var claim=redis.transition("claim","",token,LEASE,"");
            if (claim.isEmpty()) return;
            var task=new Active(claim.get(0),token);
            active=task;
            work=worker.submit(()->task.run(claim.get(1)));
        } catch (RuntimeException e) {
            // Fail closed. No local replay on a lost command acknowledgement.
            interrupt();
        }
    }
    private void interrupt() {
        if (work!=null && !work.isDone() && !active.finished) {
            // Future.cancel reports done even if the model client ignores interruption.
            // Keep the Future live until the worker has actually left the task.
            active.stop();
        }
    }
    private final class Active implements EventSink {
        final String id,token;
        volatile boolean lost,finished;
        private Thread executing;

        synchronized void stop() {
            lost=true;
            if (executing!=null) executing.interrupt();
        }
        Active(String id,String token) { this.id=id; this.token=token; }
        public boolean interrupted() { return lost; }
        public void emit(String type,Object data) throws IOException {
            if (lost || finished) throw new InterruptedIOException();
            String next=switch (type) { case "done"->"done"; case "error"->"failed"; default->"running"; };
            try {
                if (!redis.transition("emit",id,token,JSON.writeValueAsString(new Event(type,data)),next).isEmpty()) {
                    finished=!"running".equals(next);
                    return;
                }
            } catch (RuntimeException ignored) { /* ownership can no longer be verified */ }
            lost=true;
            throw new InterruptedIOException();
        }
        void run(String query) {
            synchronized (this) {
                if (lost) return;
                executing=Thread.currentThread();
            }
            try { runner.run(JSON.readValue(query,ReviewAgent.Query.class),this); }
            catch (IOException | RuntimeException ignored) { /* no exception details in shared results */ }
            finally {
                synchronized (this) { executing=null; }
                if (!finished && !lost) {
                    try { emit("error","复盘中断，未自动重试模型请求。"); }
                    catch (IOException ignored) { /* lease expiry resolves the receipt */ }
                }
            }
        }
    }
    public synchronized void close() {
        clock.shutdownNow();
        interrupt();
        worker.shutdownNow();
    }
}
