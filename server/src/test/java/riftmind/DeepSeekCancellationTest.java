package riftmind;

import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

final class DeepSeekCancellationTest {
    static void run() throws Exception {
        var calls=new AtomicInteger();
        var entered=new CountDownLatch(1);
        DeepSeek.Transport transport=body->{
            if (calls.incrementAndGet()==1) {
                entered.countDown();
                new CountDownLatch(1).await();
            }
            return new DeepSeek.Reply(200,"""
                {"choices":[{"message":{"content":"完成"}}],"usage":{"prompt_tokens":12,"completion_tokens":8}}
                """);
        };
        var model=new DeepSeek(null,null,transport);
        var interrupted=new AtomicReferenceHolder<DeepSeek.Answer>();
        var worker=new Thread(()->interrupted.value=model.complete("system",Map.of("问题","取消"),64));
        worker.start();
        assertTrue(entered.await(2,TimeUnit.SECONDS));
        worker.interrupt();
        worker.join(2000);
        assertFalse(worker.isAlive(),"被中断的模型调用必须退出");
        assertTrue(worker.isInterrupted(),"模型调用必须保留中断状态");
        assertNotNull(interrupted.value);
        assertFalse(interrupted.value.error().isEmpty());

        var next=model.complete("system",Map.of("问题","下一次"),64);
        assertEquals("",next.error());
        assertEquals("完成",next.text());
        assertEquals(2,calls.get(),"中断后应释放模型调用许可");
    }

    private static final class AtomicReferenceHolder<T> {
        volatile T value;
    }

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("DeepSeek cancellation lifecycle tests passed");
    }
}
