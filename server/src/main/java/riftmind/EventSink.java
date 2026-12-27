package riftmind;

import java.io.IOException;

/** One ordered stream, independent of HTTP, in-memory receipts or Redis. */
@FunctionalInterface
interface EventSink {
    void emit(String type,Object data) throws IOException;
    default boolean interrupted() { return false; }

    @FunctionalInterface
    interface Stream {
        void publish(EventSink sink) throws IOException;
    }
}
