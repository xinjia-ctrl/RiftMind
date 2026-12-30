package riftmind.knowledge;

import java.util.List;
import java.util.concurrent.*;

/** Both channels see the same catalog snapshot and filtered candidates. */
public final class RetrievalChannels implements AutoCloseable {
    public record Request(List<Doc> all,List<Doc> candidates,String raw,String normalized) {}
    public record Rankings(List<String> keyword,List<String> vector) {}

    @FunctionalInterface
    public interface Channel { List<String> rank(Request request); }

    private final Channel keyword;
    private final Channel vector;
    private final ThreadPoolExecutor workers;
    private final long budgetNanos;

    public RetrievalChannels(Channel keyword,Channel vector,int concurrency,long budgetMillis) {
        this.keyword=keyword;
        this.vector=vector;
        budgetNanos=TimeUnit.MILLISECONDS.toNanos(budgetMillis);
        // No queue: when all workers are occupied, serve the local ranking immediately.
        workers=new ThreadPoolExecutor(0,concurrency,30,TimeUnit.SECONDS,new SynchronousQueue<>(),task->{
            var thread=new Thread(task,"riftmind-vector-search");
            thread.setDaemon(true);
            return thread;
        });
    }

    public Rankings rank(Request request,boolean keywordOnly) {
        if (keywordOnly || Thread.currentThread().isInterrupted()) return local(request);
        long start=System.nanoTime();
        Future<List<String>> pending;
        try {
            pending=workers.submit(()->vector.rank(request));
        } catch (RejectedExecutionException busy) {
            return local(request);
        }
        try {
            var lexical=keyword.rank(request);
            long remaining=budgetNanos-(System.nanoTime()-start);
            try {
                return new Rankings(lexical,pending.get(Math.max(0,remaining),TimeUnit.NANOSECONDS));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException ex) {
                if (ex.getCause() instanceof Error error) throw error;
            } catch (TimeoutException | CancellationException ignored) {
                // The optional channel cannot hold up an otherwise valid local response.
            }
            return new Rankings(lexical,List.of());
        } finally {
            pending.cancel(true);
        }
    }

    private Rankings local(Request request) {
        return new Rankings(keyword.rank(request),List.of());
    }

    @Override public void close() { workers.shutdownNow(); }
}
