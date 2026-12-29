package riftmind;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.server.ResponseStatusException;
import riftmind.ReviewAgent.Query;

@RestController
final class ReviewAgentController {
    private final ReviewAgent agent;

    ReviewAgentController(ReviewAgent agent) { this.agent=agent; }

    @PostMapping("/api/v1/coach/agent/evaluate")
    ResponseEntity<ReviewMetrics.Snapshot> evaluate(HttpServletRequest request) {
        String host="127.0.0.1:"+request.getLocalPort();
        if (!host.equals(request.getHeader("Host")) || !("http://"+host).equals(request.getHeader("Origin"))
                || !"1".equals(request.getHeader("X-RiftMind-Evaluate")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(agent.evaluate());
    }

    @GetMapping("/api/v1/coach/agent/metrics")
    ResponseEntity<ReviewMetrics.Snapshot> metrics() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(agent.metrics());
    }

    @PostMapping(value="/api/v1/coach/agent",consumes="application/json",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> start(@RequestBody Query query,HttpServletRequest request) {
        CloudAccess.checkOrigin(request);
        ReviewAgent.validate(query);
        riftmind.access.AccountGate.requireSnapshot(request,query.snapshot());
        return Sse.response(out->agent.run(query,out));
    }
}
