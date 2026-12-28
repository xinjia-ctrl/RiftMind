package riftmind;

import riftmind.review.ReviewJobState;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ReviewJobStateTest {
    @Test
    void queuedJobsCanStartOrStopBeforeExecution() {
        assertTrue(ReviewJobState.QUEUED.canTransitionTo(ReviewJobState.RUNNING));
        assertTrue(ReviewJobState.QUEUED.canTransitionTo(ReviewJobState.CANCELLED));
        assertTrue(ReviewJobState.QUEUED.canTransitionTo(ReviewJobState.TIMEOUT));
        assertFalse(ReviewJobState.QUEUED.canTransitionTo(ReviewJobState.DONE));
        assertFalse(ReviewJobState.QUEUED.canTransitionTo(ReviewJobState.FAILED));
    }

    @Test
    void runningJobsCanEmitProgressAndFinishOnlyOnce() {
        assertTrue(ReviewJobState.RUNNING.canTransitionTo(ReviewJobState.RUNNING));
        for (var terminal: new ReviewJobState[]{ReviewJobState.DONE,ReviewJobState.FAILED,
                ReviewJobState.CANCELLED,ReviewJobState.TIMEOUT}) {
            assertTrue(ReviewJobState.RUNNING.canTransitionTo(terminal));
            assertTrue(terminal.terminal());
            assertFalse(terminal.canTransitionTo(ReviewJobState.RUNNING));
            assertFalse(terminal.canTransitionTo(ReviewJobState.DONE));
        }
    }

    @Test
    void invalidTransitionsAreRejectedAndWireValuesRemainStable() {
        assertEquals(ReviewJobState.RUNNING,ReviewJobState.from("running"));
        assertEquals("cancelled",ReviewJobState.CANCELLED.value());
        assertThrows(IllegalStateException.class,
            ()->ReviewJobState.DONE.requireTransitionTo(ReviewJobState.FAILED));
        assertThrows(IllegalArgumentException.class,()->ReviewJobState.from("unknown"));
    }
    public static void main(String[] args) {
        var test=new ReviewJobStateTest();
        test.queuedJobsCanStartOrStopBeforeExecution();
        test.runningJobsCanEmitProgressAndFinishOnlyOnce();
        test.invalidTransitionsAreRejectedAndWireValuesRemainStable();
        System.out.println("Review job state tests passed");
    }
}
