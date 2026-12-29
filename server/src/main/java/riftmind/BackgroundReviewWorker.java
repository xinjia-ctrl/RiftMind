package riftmind;

import java.util.concurrent.*;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@org.springframework.context.annotation.Profile("!accounts")
final class BackgroundReviewWorker implements DisposableBean {
    private final BackgroundReviews reviews;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();

    BackgroundReviewWorker(BackgroundReviews reviews) { this.reviews=reviews; }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        worker.scheduleWithFixedDelay(reviews::tick,1,2,TimeUnit.SECONDS);
    }

    @Override public void destroy() {
        reviews.stopWorker();
        worker.shutdownNow();
    }
}
