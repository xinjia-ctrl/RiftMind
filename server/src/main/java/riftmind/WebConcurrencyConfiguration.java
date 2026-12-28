package riftmind;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Keep long-lived MVC streaming responses off the servlet request pool. */
@Configuration(proxyBeanMethods=false)
class WebConcurrencyConfiguration implements WebMvcConfigurer {
    static final int CORE_THREADS=2;
    static final int MAX_THREADS=4;
    static final int QUEUE_CAPACITY=16;
    static final long ASYNC_TIMEOUT_MS=180_000;

    private final ThreadPoolTaskExecutor executor;

    WebConcurrencyConfiguration() {
        executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(CORE_THREADS);
        executor.setMaxPoolSize(MAX_THREADS);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix("riftmind-mvc-async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
    }

    @org.springframework.context.annotation.Bean
    ThreadPoolTaskExecutor mvcAsyncExecutor() {
        return executor;
    }

    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setTaskExecutor(executor);
        configurer.setDefaultTimeout(ASYNC_TIMEOUT_MS);
    }
}
