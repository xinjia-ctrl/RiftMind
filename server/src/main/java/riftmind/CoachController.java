package riftmind;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import riftmind.Coach.Question;

@RestController
@RequestMapping("/api/v1/coach")
final class CoachController {
    private final Coach coach;

    CoachController(Coach coach) { this.coach=coach; }

    @GetMapping("/metrics")
    public ResponseEntity<CoachMetrics.Snapshot> metrics() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(coach.metrics());
    }

    @PostMapping(produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> ask(@RequestBody Question input,HttpServletRequest request) {
        boolean cloud=request.getHeader("X-RiftMind-Cloud")!=null;
        if (cloud) CloudAccess.checkOrigin(request);
        return Sse.response(coach.ask(input,cloud,cloud && "1".equals(request.getHeader("X-RiftMind-Synthesize"))));
    }
}
