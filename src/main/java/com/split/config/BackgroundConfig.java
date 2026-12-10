package com.split.config;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Turns on @Async and @Scheduled (without these annotations they silently do nothing) and defines the thread pool for
 * mail dispatching. The pool is small and bounded: when it is full, extra "wake up" requests are dropped, which is
 * safe because the 30 second poller picks the rows up anyway.
 */
@Configuration
@EnableAsync
@EnableScheduling
class BackgroundConfig {

    private static final Logger log = LoggerFactory.getLogger(BackgroundConfig.class);

    @Bean(name = "mailExecutor")
    Executor mailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("mail-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(20);
        executor.setRejectedExecutionHandler((task, pool) -> {
            if (!(pool instanceof ThreadPoolExecutor) || !pool.isShutdown()) {
                log.debug("Mail dispatch request dropped: the pool is busy, the poller will pick the rows up");
            }
        });
        return executor;
    }
}
