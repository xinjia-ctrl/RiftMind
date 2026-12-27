package riftmind;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;

@RestController
final class ReviewCoachController {
    private final ReviewCoach coach;

    ReviewCoachController(ReviewCoach coach) { this.coach=coach; }

    @PostMapping("/api/v1/coach/review")
    ResponseEntity<ReviewCoach.Result> review(@RequestBody ReviewCoach.Summary summary) throws IOException {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(coach.review(summary));
    }
}
