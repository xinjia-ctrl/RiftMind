package riftmind;

import riftmind.review.EventSink;

import riftmind.access.DailyQuota;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.json.JsonMapper;

/** HTTP SSE sink. A failed socket write is a terminal cancellation signal for this run. */
final class Sse implements EventSink {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private final OutputStream output;
    private volatile boolean disconnected;

    Sse(OutputStream output) { this.output=output; }

    @Override public boolean interrupted() {
        return disconnected || Thread.currentThread().isInterrupted();
    }

    @Override public void emit(String type,Object data) throws IOException {
        if (interrupted()) throw new InterruptedIOException("SSE client disconnected");
        try {
            output.write(("event: "+type+"\ndata: "+JSON.writeValueAsString(data)+"\n\n")
                .getBytes(StandardCharsets.UTF_8));
            output.flush();
        } catch (IOException failure) {
            disconnected=true;
            Thread.currentThread().interrupt();
            throw failure;
        }
    }

    static ResponseEntity<StreamingResponseBody> response(Stream stream) {
        var owner=DailyQuota.owner();
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore())
            .body(output->{
                try (var scope=DailyQuota.bind(owner)) { stream.publish(new Sse(output)); }
            });
    }
}
