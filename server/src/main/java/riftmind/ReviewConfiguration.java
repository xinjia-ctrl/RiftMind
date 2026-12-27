package riftmind;

import java.nio.file.Path;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Select adapters once, before accepting requests or starting workers. */
@Configuration(proxyBeanMethods=false)
class ReviewConfiguration {
    @Bean ReviewMetrics reviewMetrics(@Value("${RIFTMIND_REVIEW_DB:}") String path) {
        return new ReviewMetrics(path);
    }

    @Bean ReviewQueue reviewQueue(ReviewAgent agent,Optional<ReviewRedis> redis) {
        if (redis.isPresent()) return new DistributedReviews(redis.get(),agent::queued);
        return new LocalReviewQueue(agent::queued);
    }

    @Bean ReviewJobs reviewJobs(ReviewQueue queue) {
        return new ReviewJobs(queue,180_000);
    }

    @Bean BackgroundReviews backgroundReviews(RiotHistory riot,ReviewCoach coach) {
        var store=new BackgroundReviewStore(Path.of(".knowledge","background-v1.json"));
        return new BackgroundReviews(riot,coach,store,System::currentTimeMillis);
    }
}
