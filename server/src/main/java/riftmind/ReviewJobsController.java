package riftmind;

import riftmind.access.DailyQuota;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import riftmind.ReviewJobs.*;
import static riftmind.access.AccountGate.jobId;

@RestController
@RequestMapping("/api/v1/coach/agent/jobs")
final class ReviewJobsController {
    private final ReviewJobs jobs;

    ReviewJobsController(ReviewJobs jobs) { this.jobs=jobs; }

    private static ResponseEntity<Page> reply(Page page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page);
    }
    @GetMapping("/mode")
    public ResponseEntity<Map<String,String>> mode() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("mode",jobs.mode()));
    }
    @PostMapping(consumes="application/json")
    public ResponseEntity<Page> submit(@RequestBody Submit request,HttpServletRequest http) {
        CloudAccess.checkOrigin(http);
        if (request.query()!=null) riftmind.access.AccountGate.requireSnapshot(http,request.query().snapshot());
        // Discard any owner supplied in a request before handing work to another thread.
        var query=request.query()==null ? null : request.query().forOwner(DailyQuota.owner());
        return reply(jobs.enqueue(new Submit(jobId(http,request.id()),query)));
    }
    @PostMapping(value="/read",consumes="application/json")
    public ResponseEntity<Page> poll(@RequestBody Cursor cursor,HttpServletRequest http) {
        CloudAccess.checkOrigin(http);
        return reply(jobs.read(new Cursor(jobId(http,cursor.id()),cursor.after()),false));
    }
    @PostMapping(value="/cancel",consumes="application/json")
    public ResponseEntity<Page> cancel(@RequestBody Cursor cursor,HttpServletRequest http) {
        CloudAccess.checkOrigin(http);
        return reply(jobs.read(new Cursor(jobId(http,cursor.id()),cursor.after()),true));
    }
}
