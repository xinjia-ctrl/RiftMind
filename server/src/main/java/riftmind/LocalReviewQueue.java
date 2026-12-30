package riftmind;

import riftmind.review.EventSink;

import riftmind.review.ReviewJobState;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static org.springframework.http.HttpStatus.*;
import riftmind.ReviewJobs.*;

final class LocalReviewQueue implements ReviewQueue {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private final Runner runner;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(3));
    private final ScheduledThreadPoolExecutor clock=new ScheduledThreadPoolExecutor(1);
    private final Map<UUID,Job> jobs=new HashMap<>();

    LocalReviewQueue(Runner runner) {
        this.runner=runner;
        clock.setRemoveOnCancelPolicy(true);
    }
    @Override public String mode() { return "local"; }

    static final class Job implements EventSink {
        final ReviewAgent.Query query;
        private final List<Event> events=new ArrayList<>();
        private ReviewJobState state=ReviewJobState.QUEUED;
        private Future<?> work;
        private ScheduledFuture<?> deadline;
        Job(ReviewAgent.Query query) { this.query=query; }
        public synchronized boolean interrupted() { return state==ReviewJobState.TIMEOUT || state==ReviewJobState.CANCELLED; }
        synchronized boolean terminal() { return state.terminal(); }
        synchronized boolean begin() {
            if (state!=ReviewJobState.QUEUED) return false;
            state.requireTransitionTo(ReviewJobState.RUNNING);
            state=ReviewJobState.RUNNING;
            return true;
        }
        public synchronized void emit(String type,Object data) throws IOException {
            if (state!=ReviewJobState.RUNNING) throw new InterruptedIOException();
            // Evidence lists may get more entries after publication.
            events.add(new Event(type,JSON.valueToTree(data)));
            if (type.equals("done")) transition(ReviewJobState.DONE);
            if (type.equals("error")) transition(ReviewJobState.FAILED);
            if (terminal() && deadline!=null) deadline.cancel(false);
        }
        private void transition(ReviewJobState next) {
            state.requireTransitionTo(next);
            state=next;
        }
        synchronized void stop(String outcome,String reason) {
            if (terminal()) return;
            transition(ReviewJobState.from(outcome));
            events.add(new Event("error",reason));
            if (deadline!=null) deadline.cancel(false);
            if (work!=null && !outcome.equals("failed")) work.cancel(true);
        }
        synchronized Page page(int after) {
            if (after<0 || after>events.size()) throw new ResponseStatusException(BAD_REQUEST);
            return new Page(state.value(),events.size(),List.copyOf(events.subList(after,events.size())));
        }
    }

    private void execute(Job job) {
        if (!job.begin()) return;
        try { runner.run(job.query,job); }
        catch (IOException | RuntimeException ignored) { /* never expose payloads or exception details */ }
        finally { job.stop("failed","复盘中断，未自动重试模型请求。"); }
    }

    @Override public synchronized Page submit(Submit request,long deadlineMs) {
        var existing=jobs.get(request.id());
        if (existing!=null) {
            if (!existing.query.equals(request.query())) throw new ResponseStatusException(CONFLICT);
            return existing.page(0);
        }
        worker.purge();
        if (jobs.size()>=100) throw new ResponseStatusException(TOO_MANY_REQUESTS);
        var job=new Job(request.query());
        synchronized (job) {
            try { job.work=worker.submit(()->execute(job)); }
            catch (RejectedExecutionException ex) { throw new ResponseStatusException(TOO_MANY_REQUESTS); }
            job.deadline=clock.schedule(()->job.stop("timeout","复盘超时，已停止后续步骤。已发出的请求仍可能计费。"),
                deadlineMs,TimeUnit.MILLISECONDS);
            jobs.put(request.id(),job);
            clock.schedule(()->expire(request.id()),10,TimeUnit.MINUTES);
            return job.page(0);
        }
    }
    private synchronized void expire(UUID id) { jobs.remove(id); }
    @Override public synchronized Page read(Cursor cursor,boolean cancel) {
        var job=jobs.get(cursor.id());
        if (job==null) throw new ResponseStatusException(NOT_FOUND);
        if (cancel) {
            job.page(cursor.after());
            job.stop("cancelled","任务已取消，已发出的请求仍可能计费。");
            worker.purge();
        }
        return job.page(cursor.after());
    }
    @Override public synchronized void close() {
        jobs.values().forEach(j->j.stop("cancelled","服务已停止。"));
        clock.shutdownNow();
        worker.shutdownNow();
        jobs.clear();
    }
}
