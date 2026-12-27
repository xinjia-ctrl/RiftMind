package riftmind;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import riftmind.BackgroundReviews.Status;
import riftmind.RiotHistory.Query;

@RestController
@RequestMapping("/api/v1/background")
final class BackgroundReviewsController {
    private final BackgroundReviews reviews;

    BackgroundReviewsController(BackgroundReviews reviews) { this.reviews=reviews; }

    private static ResponseEntity<Status> reply(Status status) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(status);
    }

    @GetMapping
    ResponseEntity<Status> status() { return reply(reviews.status()); }

    @PostMapping(value="/start",consumes="application/json")
    ResponseEntity<Status> start(@RequestBody Query query) { return reply(reviews.start(query)); }

    @PostMapping(value="/pause",consumes="application/json")
    ResponseEntity<Status> pause(@RequestBody Query query) { return reply(reviews.pause(query)); }

    @DeleteMapping(consumes="application/json")
    ResponseEntity<Status> clear(@RequestBody Query query) throws IOException { return reply(reviews.clear(query)); }
}
