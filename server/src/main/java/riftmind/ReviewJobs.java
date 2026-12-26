package riftmind;

import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static org.springframework.http.HttpStatus.*;

/** Job receipts with an optional shared Redis queue. A lost HTTP connection never schedules another model call. */
@RestController
@RequestMapping("/api/v1/coach/agent/jobs")
public class ReviewJobs implements DisposableBean {
    public record Submit(UUID id,ReviewAgent.Query query) {}
    public record Cursor(UUID id,int after) {}
    public record Event(String type,Object data) {}
    public record Page(String state,int next,List<Event> events) {}
    interface Runner { void run(ReviewAgent.Query query,ReviewAgent.Events out) throws IOException; }
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private final Runner runner;
    private DistributedReviews distributed;
    private final long deadlineMs;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(3));
    private final ScheduledThreadPoolExecutor clock=new ScheduledThreadPoolExecutor(1);
    private final Map<UUID,Job> jobs=new HashMap<>();

    @Autowired
    public ReviewJobs(ReviewAgent agent,Optional<ReviewRedis> redis) {
        this(agent);
        redis.ifPresent(store->distributed=new DistributedReviews(store,runner));
    }
    public ReviewJobs(ReviewAgent agent) { this(agent::queued,180_000); }
    ReviewJobs(Runner runner,long deadlineMs) {
        this.runner=runner;
        this.deadlineMs=deadlineMs;
        clock.setRemoveOnCancelPolicy(true);
    }

    static final class Job implements ReviewAgent.Events {
        final ReviewAgent.Query query;
        private final List<Event> events=new ArrayList<>();
        private String state="queued";
        private Future<?> work;
        private ScheduledFuture<?> deadline;
        Job(ReviewAgent.Query query) { this.query=query; }
        public synchronized boolean interrupted() { return state.equals("timeout") || state.equals("cancelled"); }
        synchronized boolean terminal() { return !state.equals("queued") && !state.equals("running"); }
        synchronized boolean begin() {
            if (terminal()) return false;
            state="running";
            return true;
        }
        public synchronized void emit(String type,Object data) throws IOException {
            if (terminal()) throw new InterruptedIOException();
            // Evidence lists may get more entries after publication.
            events.add(new Event(type,JSON.valueToTree(data)));
            if (type.equals("done")) state="done";
            if (type.equals("error")) state="failed";
            if (terminal() && deadline!=null) deadline.cancel(false);
        }
        synchronized void stop(String outcome,String reason) {
            if (terminal()) return;
            state=outcome;
            events.add(new Event("error",reason));
            if (deadline!=null) deadline.cancel(false);
            if (work!=null && !outcome.equals("failed")) work.cancel(true);
        }
        synchronized Page page(int after) {
            if (after<0 || after>events.size()) throw new ResponseStatusException(BAD_REQUEST);
            return new Page(state,events.size(),List.copyOf(events.subList(after,events.size())));
        }
    }

    private void execute(Job job) {
        if (!job.begin()) return;
        try { runner.run(job.query,job); }
        catch (IOException | RuntimeException ignored) { /* never expose payloads or exception details */ }
        finally { job.stop("failed","复盘中断，未自动重试模型请求。"); }
    }

    synchronized Page enqueue(Submit request) {
        if (request.id()==null || request.query()==null) throw new ResponseStatusException(BAD_REQUEST);
        ReviewAgent.validate(request.query());
        if (distributed!=null) return distributed.submit(request,deadlineMs);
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
    synchronized Page read(Cursor cursor,boolean cancel) {
        if (distributed!=null) return distributed.read(cursor,cancel);
        var job=jobs.get(cursor.id());
        if (job==null) throw new ResponseStatusException(NOT_FOUND);
        if (cancel) {
            job.page(cursor.after());
            job.stop("cancelled","任务已取消，已发出的请求仍可能计费。");
            worker.purge();
        }
        return job.page(cursor.after());
    }
    private static ResponseEntity<Page> reply(Page page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page);
    }
    @GetMapping("/mode")
    public ResponseEntity<Map<String,String>> mode() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("mode",distributed==null?"local":"redis"));
    }
    @PostMapping(consumes="application/json")
    public ResponseEntity<Page> submit(@RequestBody Submit request,HttpServletRequest http) {
        DeepSeek.checkOrigin(http);
        return reply(enqueue(request));
    }
    @PostMapping(value="/read",consumes="application/json")
    public ResponseEntity<Page> poll(@RequestBody Cursor cursor,HttpServletRequest http) {
        DeepSeek.checkOrigin(http);
        return reply(read(cursor,false));
    }
    @PostMapping(value="/cancel",consumes="application/json")
    public ResponseEntity<Page> cancel(@RequestBody Cursor cursor,HttpServletRequest http) {
        DeepSeek.checkOrigin(http);
        return reply(read(cursor,true));
    }
    @Override public synchronized void destroy() {
        if (distributed!=null) distributed.close();
        jobs.values().forEach(j->j.stop("cancelled","服务已停止。"));
        clock.shutdownNow();
        worker.shutdownNow();
        jobs.clear();
    }
}
