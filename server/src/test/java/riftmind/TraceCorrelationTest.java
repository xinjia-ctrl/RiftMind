package riftmind;

import riftmind.review.EventSink;
import riftmind.review.ReviewExecution;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

final class TraceCorrelationTest {
    static void run() throws Exception {
        var metrics=new ReviewMetrics();
        var execution=new ReviewExecution(metrics);
        var events=new ArrayList<ReviewJobs.Event>();
        EventSink sink=(type,data)->events.add(new ReviewJobs.Event(type,data));
        execution.direct(true,sink,
            session->session.complete("done"));

        assertEquals(List.of("trace","done"),events.stream().map(ReviewJobs.Event::type).toList());
        @SuppressWarnings("unchecked")
        var payload=(Map<String,Object>)events.get(0).data();
        String eventId=(String)payload.get("id");
        assertNotNull(UUID.fromString(eventId));
        assertEquals("ReAct",payload.get("mode"));
        var stored=metrics.snapshot().recent().get(0);
        assertEquals(eventId,stored.id(),"SSE 与持久化 Trace 必须使用同一个 ID");
        assertEquals("ReAct",stored.mode());
        assertEquals("完成",stored.outcome());
    }

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("Trace correlation tests passed");
    }
}
