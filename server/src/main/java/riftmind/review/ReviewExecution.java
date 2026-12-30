package riftmind.review;

import riftmind.agent.ModelResult;

import java.io.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/** Direct and queued reviews share a permit. Only admitted requests produce a trace. */
public final class ReviewExecution {
    @FunctionalInterface
    public interface Work { void execute(Session session) throws IOException; }

    /** One trace per admitted request. Implementations own timing and storage. */
    public interface Trace {
        String id();
        <T> T measure(String name,boolean model,Supplier<T> task);
        void fallback();
        void outcome(String value);
        void finish();
    }

    @FunctionalInterface
    public interface Traces { Trace start(boolean react); }

    private final Semaphore slot=new Semaphore(1);
    private final Traces traces;

    public ReviewExecution(Traces traces) { this.traces=traces; }

    public void direct(boolean react,EventSink out,Work work) throws IOException {
        if (!slot.tryAcquire()) { out.emit("error","已有复盘正在进行。"); return; }
        try { track(react,out,work); }
        catch (RuntimeException ex) { out.emit("error","复盘中断，已获取的证据仍可查看。"); }
        finally { slot.release(); }
    }

    public void queued(boolean react,EventSink out,Work work) throws IOException {
        try { slot.acquire(); }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
        try { track(react,out,work); }
        finally { slot.release(); }
    }

    private void track(boolean react,EventSink out,Work work) throws IOException {
        var trace=traces.start(react);
        var session=new Session(out,trace);
        try {
            session.checkActive();
            out.emit("trace",Map.of("id",trace.id(),"mode",react?"ReAct":"规划"));
            work.execute(session);
        } catch (IOException ex) {
            trace.outcome("中断");
            throw ex;
        } finally {
            if (session.interrupted()) trace.outcome("中断");
            trace.finish();
        }
    }

    public static final class Session implements EventSink {
        private final EventSink sink;
        private final Trace trace;

        private Session(EventSink sink,Trace trace) {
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

        public <T extends ModelResult> Optional<T> model(String name,Supplier<T> call) throws IOException {
            checkActive();
            T result=trace.measure(name,true,call);
            if (!result.error().isEmpty()) {
                emit("error",result.error());
                return Optional.empty();
            }
            emit("usage",List.of(result.inputTokens(),result.outputTokens()));
            return Optional.of(result);
        }

        public List<String> tool(String name,Supplier<List<String>> call) throws IOException {
            checkActive();
            return trace.measure(name,false,call);
        }

        public void fallback(String message) throws IOException {
            trace.fallback();
            emit("step",message);
        }

        public void complete(String text) throws IOException {
            checkActive();
            emit("done",text);
            trace.outcome("完成");
        }
    }
}
