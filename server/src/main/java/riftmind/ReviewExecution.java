package riftmind;

import riftmind.agent.ModelResult;

import java.io.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/** Direct and queued reviews share a permit. Only admitted requests produce a trace. */
final class ReviewExecution {
    @FunctionalInterface
    interface Work { void execute(Session session) throws IOException; }

    private final Semaphore slot=new Semaphore(1);
    private final ReviewMetrics metrics;

    ReviewExecution(ReviewMetrics metrics) { this.metrics=metrics; }

    void direct(ReviewAgent.Query query,EventSink out,Work work) throws IOException {
        if (!slot.tryAcquire()) { out.emit("error","已有复盘正在进行。"); return; }
        try { track(query,out,work); }
        catch (RuntimeException ex) { out.emit("error","复盘中断，已获取的证据仍可查看。"); }
        finally { slot.release(); }
    }

    void queued(ReviewAgent.Query query,EventSink out,Work work) throws IOException {
        try { slot.acquire(); }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
        try { track(query,out,work); }
        finally { slot.release(); }
    }

    private void track(ReviewAgent.Query query,EventSink out,Work work) throws IOException {
        var trace=new ReviewMetrics.Run();
        var session=new Session(out,trace);
        try {
            session.checkActive();
            out.emit("trace",Map.of("id",trace.id,"mode",Boolean.TRUE.equals(query.react())?"ReAct":"规划"));
            work.execute(session);
        } catch (IOException ex) {
            trace.outcome="中断";
            throw ex;
        } finally {
            if (session.interrupted()) trace.outcome="中断";
            metrics.record(trace,Boolean.TRUE.equals(query.react()));
        }
    }

    static final class Session implements EventSink {
        private final EventSink sink;
        private final ReviewMetrics.Run trace;

        private Session(EventSink sink,ReviewMetrics.Run trace) {
            this.sink=sink;
            this.trace=trace;
        }

        @Override public boolean interrupted() {
            return Thread.currentThread().isInterrupted() || sink.interrupted();
        }

        private void checkActive() throws InterruptedIOException {
            if (interrupted()) throw new InterruptedIOException();
        }

        @Override public void emit(String type,Object data) throws IOException {
            sink.emit(type,data);
        }

        <T extends ModelResult> Optional<T> model(String name,Supplier<T> call) throws IOException {
            checkActive();
            T result=trace.measure(name,true,call);
            if (!result.error().isEmpty()) {
                emit("error",result.error());
                return Optional.empty();
            }
            emit("usage",List.of(result.inputTokens(),result.outputTokens()));
            return Optional.of(result);
        }

        List<String> tool(String name,ReviewTools registry) throws IOException {
            checkActive();
            return trace.measure(name,false,()->registry.execute(name));
        }

        void fallback(String message) throws IOException {
            trace.fallbacks++;
            emit("step",message);
        }

        void complete(String text) throws IOException {
            checkActive();
            emit("done",text);
            trace.outcome="完成";
        }
    }
}
