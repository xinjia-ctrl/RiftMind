package riftmind;

import riftmind.review.ReviewExecution;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

final class SseLifecycleTest {
    static void run() throws Exception {
        var normal=new ByteArrayOutputStream();
        var stream=new Sse(normal);
        stream.emit("step","开始");
        assertTrue(normal.toString(StandardCharsets.UTF_8).contains("event: step\ndata: \"开始\""));
        assertFalse(stream.interrupted());

        var writes=new AtomicInteger();
        OutputStream broken=new OutputStream() {
            @Override public void write(int value) throws IOException {
                writes.incrementAndGet();
                throw new IOException("client closed");
            }
            @Override public void write(byte[] bytes,int offset,int length) throws IOException {
                writes.incrementAndGet();
                throw new IOException("client closed");
            }
        };
        var disconnected=new Sse(broken);
        var metrics=new ReviewMetrics();
        var execution=new ReviewExecution(metrics);
        var query=new ReviewAgent.Query("snapshot","断线测试");
        var modelCalls=new AtomicInteger();
        try {
            assertThrows(IOException.class,()->execution.direct(Boolean.TRUE.equals(query.react()),disconnected,session->{
                session.emit("step","写入时发现客户端断开");
                session.model("不得继续调用",()->{
                    modelCalls.incrementAndGet();
                    return new DeepSeek.Answer("不应执行",0,0,false,"");
                });
            }));
            assertTrue(disconnected.interrupted());
            assertEquals(0,modelCalls.get());
            assertEquals(1,metrics.snapshot().interrupted());

            assertThrows(InterruptedIOException.class,()->disconnected.emit("step","不得再次写入"));
            assertEquals(1,writes.get());
        } finally {
            Thread.interrupted();
        }
    }

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("SSE disconnect lifecycle tests passed");
    }
}
