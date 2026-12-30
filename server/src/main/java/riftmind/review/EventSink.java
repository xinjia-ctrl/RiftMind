package riftmind.review;

import java.io.IOException;

/** One ordered stream, independent of HTTP, in-memory receipts or Redis. */
@FunctionalInterface
public interface EventSink {
    void emit(String type,Object data) throws IOException;
    default boolean interrupted() { return false; }

    @FunctionalInterface
    interface Stream {
        void publish(EventSink sink) throws IOException;
    }
}
