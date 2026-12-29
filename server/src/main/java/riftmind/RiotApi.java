package riftmind;

import java.util.Map;
import java.util.function.Supplier;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** Keep HTTP responses out of background sync, coaching and dialogue. */
@RestController
@RequestMapping("/api/v1/riot")
public class RiotApi {
    private final RiotHistory history;
    public RiotApi(RiotHistory history) { this.history=history; }

    @PostMapping(value="/history",consumes="application/json")
    public ResponseEntity<?> feed(@RequestBody RiotHistory.Query query, jakarta.servlet.http.HttpServletRequest request) {
        var result = history(query);
        if (result.getBody() instanceof RiotHistory.Feed feed)
            riftmind.access.AccountGate.rememberSnapshot(request,feed.snapshot());
        return result;
    }

    ResponseEntity<?> history(RiotHistory.Query query) {
        return respond(()->history.history(query));
    }

    @PostMapping(value="/review",consumes="application/json")
    public ResponseEntity<?> review(@RequestBody RiotHistory.ReviewQuery query) {
        return respond(()->history.review(query));
    }

    private ResponseEntity<?> respond(Supplier<?> load) {
        var headers=new HttpHeaders();
        headers.setCacheControl("no-store");
        try {
            return ResponseEntity.ok().headers(headers).body(load.get());
        } catch (RiotClient.Failure ex) {
            if (ex.retry>0) headers.set("Retry-After",Long.toString(ex.retry));
            return ResponseEntity.status(ex.status).headers(headers).body(Map.of("error",ex.getMessage()));
        } catch (RuntimeException ex) {
            return ResponseEntity.status(502).headers(headers).body(Map.of("error","无法读取战绩，请稍后重试。"));
        }
    }
}
