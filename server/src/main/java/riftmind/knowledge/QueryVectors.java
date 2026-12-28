package riftmind.knowledge;

import java.util.*;
import java.util.concurrent.*;

/** Share only embeddings. Each caller still applies its own hero and patch filters. */
public final class QueryVectors {
    @FunctionalInterface
    public interface Encoder { String encode(String query) throws Exception; }

    private final Encoder encoder;
    private final int maxConcurrent;
    private final Map<String,CompletableFuture<String>> pending=new HashMap<>();
    private final Map<String,String> cache=new LinkedHashMap<>(128,0.75f,true) {
        protected boolean removeEldestEntry(Map.Entry<String,String> eldest) { return size()>128; }
    };

    public QueryVectors(int maxConcurrent,Encoder encoder) {
        if (maxConcurrent<1) throw new IllegalArgumentException("编码并发数必须为正");
        this.maxConcurrent=maxConcurrent;
        this.encoder=encoder;
    }

    public Optional<String> get(String query) throws Exception {
        CompletableFuture<String> result;
        boolean owner;
        synchronized (this) {
            var hit=cache.get(query);
            if (hit!=null) return Optional.of(hit);
            result=pending.get(query);
            owner=result==null;
            if (owner) {
                if (pending.size()>=maxConcurrent) return Optional.empty();
                result=new CompletableFuture<>();
                pending.put(query,result);
            }
        }
        // Neither network I/O nor waiting holds the cache lock. A waiter never cancels the owner.
        if (!owner) return Optional.of(result.get(4,TimeUnit.SECONDS));
        try {
            String vector=Objects.requireNonNull(encoder.encode(query));
            synchronized (this) { cache.put(query,vector); }
            result.complete(vector);
            return Optional.of(vector);
        } catch (Exception | Error failure) {
            result.completeExceptionally(failure);
            throw failure;
        } finally {
            synchronized (this) { pending.remove(query); }
        }
    }
}
