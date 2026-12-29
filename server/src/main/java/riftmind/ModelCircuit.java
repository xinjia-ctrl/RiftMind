package riftmind;

import java.time.Duration;
import java.util.function.LongSupplier;

/** Each provider already has a single in-flight permit, including recovery probes. */
final class ModelCircuit {
    private final LongSupplier clock;
    private int failures;
    private long opened;
    ModelCircuit() { this(System::nanoTime); }
    ModelCircuit(LongSupplier clock) { this.clock=clock; }

    synchronized boolean available() {
        return failures<3 || clock.getAsLong()-opened>=Duration.ofSeconds(30).toNanos();
    }
    synchronized void failed() {
        if (++failures>=3) opened=clock.getAsLong();
    }
    synchronized void success() { failures=0; }
}
