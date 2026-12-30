package riftmind;

import riftmind.review.ReviewExecution;

import riftmind.agent.ModelResult;

import java.util.*;
import java.util.function.Supplier;
import static riftmind.CoachMetrics.elapsed;

/** One request owns its run. Only server-defined labels and numerical measures leave it. */
final class ReviewMetrics implements ReviewExecution.Traces {
    record Step(String name,long ms,boolean ok,boolean model,int input,int output) {}
    record Trace(String id,long started,String mode,String outcome,long ms,int fallbacks,List<Step> steps) {}
    record Evaluation(long time,List<ReviewEvaluation.Check> checks) {}
    record Window(int requests,int completed,long p95,int fallbacks) {}
    record Snapshot(int requests,int completed,int interrupted,int fallbacks,long p95,
                    int tools,int models,int missing,long input,long output,List<Trace> recent,
                    List<ReviewEvaluation.Check> checks,String storage,Window latest,Window prior,
                    List<Evaluation> evaluations) {}
    @Override public Run start(boolean react) { return new Run(react); }

    final class Run implements ReviewExecution.Trace {
        private final boolean react;

        private Run(boolean react) { this.react=react; }
        @Override public String id() { return id; }
        @Override public void fallback() { fallbacks++; }
        @Override public void outcome(String value) { outcome=value; }
        @Override public void finish() { record(this,react); }

        final String id=UUID.randomUUID().toString();
        final long start=System.nanoTime(), started=System.currentTimeMillis();
        final List<Step> steps=new ArrayList<>();
        String outcome="失败";
        int fallbacks;
        @Override public <T> T measure(String name,boolean model,Supplier<T> task) {
            long before=System.nanoTime();
            int input=-1,output=-1;
            boolean ok=false;
            try {
                T value=task.get();
                if (value instanceof ModelResult a) {
                    input=a.inputTokens(); output=a.outputTokens(); ok=a.error().isEmpty();
                } else ok=true;
                return value;
            } finally {
                boolean known=ok && input>=0 && output>=0;
                steps.add(new Step(name,elapsed(before),ok,model,known?input:-1,known?output:-1));
            }
        }
    }
    private final Deque<Trace> recent=new ArrayDeque<>();
    private final Deque<Evaluation> evaluations=new ArrayDeque<>();
    private ReviewArchive archive;
    private String storage="memory";
    ReviewMetrics() { this(""); }
    ReviewMetrics(String path) {
        if (path==null || path.isBlank()) return;
        try {
            archive=new ReviewArchive(path);
            archive.load(recent,evaluations);
            storage="sqlite";
        } catch (java.sql.SQLException | RuntimeException ex) {
            recent.clear();
            evaluations.clear();
            offline();
        }
    }
    private void offline() {
        archive=null;
        storage="unavailable";
    }
    private <T> void add(Deque<T> rows,String kind,int limit,T value) {
        rows.addFirst(value);
        if (rows.size()>limit) rows.removeLast();
        if (archive!=null) {
            try { archive.append(kind,limit,value); }
            catch (java.sql.SQLException | RuntimeException ex) { offline(); }
        }
    }
    synchronized Snapshot evaluate() {
        add(evaluations,"evaluation",20,new Evaluation(System.currentTimeMillis(),ReviewEvaluation.checks()));
        return snapshot();
    }
    private Window window(int skip) {
        var batch=recent.stream().skip(skip).limit(20).toList();
        var times=batch.stream().filter(t->"完成".equals(t.outcome())).mapToLong(Trace::ms).sorted().toArray();
        return new Window(batch.size(),times.length,times.length==0?0:times[(int)Math.ceil(times.length*0.95)-1],
            batch.stream().mapToInt(Trace::fallbacks).sum());
    }
    private synchronized void record(Run run,boolean react) {
        add(recent,"trace",100,new Trace(run.id,run.started,react?"ReAct":"规划",
            run.outcome,elapsed(run.start),run.fallbacks,List.copyOf(run.steps)));

    }
    synchronized Snapshot snapshot() {
        int completed=0,interrupted=0,fallbacks=0,tools=0,models=0,missing=0;
        long input=0,output=0;
        var times=new ArrayList<Long>();
        for (var t:recent) {
            if (t.outcome().equals("完成")) { completed++; times.add(t.ms()); }
            if (t.outcome().equals("中断")) interrupted++;
            fallbacks+=t.fallbacks();
            for (var s:t.steps()) {
                if (!s.model()) { tools++; continue; }
                models++;
                if (s.input()<0) { missing++; continue; }
                input+=s.input(); output+=s.output();
            }
        }
        Collections.sort(times);
        long p95=completed==0?0:times.get((int)Math.ceil(completed*0.95)-1);
        return new Snapshot(recent.size(),completed,interrupted,fallbacks,p95,tools,models,missing,
            input,output,recent.stream().limit(10).toList(),
            evaluations.isEmpty()?ReviewEvaluation.checks():evaluations.getFirst().checks(),storage,
            window(0),window(20),List.copyOf(evaluations));
    }
}
