package riftmind;

import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import static org.junit.jupiter.api.Assertions.*;

final class WebConcurrencyConfigurationTest {
    static void run() {
        var config=new WebConcurrencyConfiguration();
        ThreadPoolTaskExecutor executor=config.mvcAsyncExecutor();
        assertEquals(WebConcurrencyConfiguration.CORE_THREADS,executor.getCorePoolSize());
        assertEquals(WebConcurrencyConfiguration.MAX_THREADS,executor.getMaxPoolSize());
        assertEquals("riftmind-mvc-async-",executor.getThreadNamePrefix());
        executor.initialize();
        try {
            var pool=executor.getThreadPoolExecutor();
            assertEquals(2,pool.getCorePoolSize());
            assertEquals(4,pool.getMaximumPoolSize());
            assertEquals(WebConcurrencyConfiguration.QUEUE_CAPACITY,pool.getQueue().remainingCapacity());
        } finally {
            executor.shutdown();
        }
    }

    public static void main(String[] args) {
        run();
        System.out.println("MVC async executor bounds passed");
    }
}
