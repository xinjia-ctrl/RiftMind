package riftmind;

import java.util.*;
import java.util.concurrent.TimeUnit;

/** 只记录受控类别、耗时和计数，不保存问题、回答或玩家信息。 */
final class CoachMetrics {
    record Step(String tool,long lookupMs,String retrieval,int hits,long answerMs,String selection) {}
    record Trace(String id,String outcome,long totalMs,long planMs,String planner,List<Step> steps) {}
    record Snapshot(int requests,int failures,int interrupted,int answered,int partial,int insufficient,long p95Ms,
                    int lookups,int hits,int modelAnswers,int fallbacks,List<Trace> recent,CloudUsage.Totals cloud) {}
    private final Deque<Trace> recent=new ArrayDeque<>();

    static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
    }
    static final class Run {
        final long start=System.nanoTime();
        boolean incomplete;
        long planMs;
        String planner="未规划";
        final List<Step> steps=new ArrayList<>();
        Trace finish(String outcome) {
            return new Trace(UUID.randomUUID().toString(),outcome,elapsed(start),planMs,planner,List.copyOf(steps));
        }
    }
    synchronized void record(Trace trace) {
        recent.addFirst(trace);
        if (recent.size()>100) recent.removeLast();
    }
    Snapshot snapshot() { return snapshot(null); }
    synchronized Snapshot snapshot(CloudUsage.Totals cloud) {
        int failed=0,interrupted=0,answered=0,partial=0,insufficient=0,lookups=0,hits=0,model=0,fallbacks=0;
        var times=new ArrayList<Long>();
        for (var trace:recent) {
            if (trace.outcome().equals("失败")) failed++;
            else if (trace.outcome().equals("中断")) interrupted++;
            else {
                times.add(trace.totalMs());
                if (trace.outcome().equals("已回答")) answered++;
                else if (trace.outcome().equals("部分回答")) partial++;
                else if (trace.outcome().equals("依据不足")) insufficient++;
            }
            for (var s:trace.steps()) {
                if (s.hits()>=0) lookups++;
                if (s.hits()>0) hits++;
            }
            if (trace.planner().startsWith("DeepSeek +")) model++;
            if (trace.planner().endsWith("规则兜底")) fallbacks++;
        }
        Collections.sort(times);
        long p95=times.isEmpty()?0:times.get((int)Math.ceil(times.size()*0.95)-1);
        return new Snapshot(recent.size(),failed,interrupted,answered,partial,insufficient,p95,lookups,hits,model,fallbacks,
            recent.stream().limit(10).toList(),cloud);
    }
}
