package riftmind;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.json.JsonMapper;

record Sse(OutputStream output) implements EventSink {
    private static final JsonMapper JSON=JsonMapper.builder().build();

    @Override public void emit(String type,Object data) throws IOException {
        output.write(("event: "+type+"\ndata: "+JSON.writeValueAsString(data)+"\n\n").getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    static ResponseEntity<StreamingResponseBody> response(Stream stream) {
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).cacheControl(CacheControl.noStore())
            .body(output->stream.publish(new Sse(output)));
    }
}
