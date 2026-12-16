package com.onecard.notification.config;

import com.onecard.notification.service.NotificationDeliveryProcessor;
import com.onecard.notification.service.NotificationRetryPolicy;
import java.time.Duration;
import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class NotificationWorkerConfiguration {
    @Bean
    NotificationRetryPolicy notificationRetryPolicy(
            @Value("${onecard.notification.worker.max-attempts:5}") int maxAttempts) {
        return new NotificationRetryPolicy(maxAttempts, Duration.ofMinutes(30));
    }

    @Bean(name = "notificationSenderExecutor", destroyMethod = "shutdown")
    Executor notificationSenderExecutor(
            @Value("${onecard.notification.worker.max-concurrency:16}") int maxConcurrency,
            @Value("${onecard.notification.worker.queue-capacity:64}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(Math.max(1, Math.min(maxConcurrency, 32)));
        executor.setMaxPoolSize(Math.max(1, Math.min(maxConcurrency, 32)));
        executor.setQueueCapacity(Math.max(1, queueCapacity));
        executor.setThreadNamePrefix("notification-sender-");
        executor.initialize();
        return executor;
    }

    @Bean
    @ConditionalOnProperty(name = "onecard.notification.worker.enabled", havingValue = "true")
    NotificationDeliveryScheduler notificationDeliveryScheduler(NotificationDeliveryProcessor processor,
            Executor notificationSenderExecutor,
            @Value("${onecard.notification.worker.batch-size:16}") int batchSize) {
        return new NotificationDeliveryScheduler(processor, notificationSenderExecutor, batchSize);
    }

    static final class NotificationDeliveryScheduler {
        private final NotificationDeliveryProcessor processor;
        private final Executor executor;
        private final int batchSize;

        NotificationDeliveryScheduler(NotificationDeliveryProcessor processor, Executor executor, int batchSize) {
            this.processor = processor;
            this.executor = executor;
            this.batchSize = Math.max(1, Math.min(batchSize, 100));
        }

        @org.springframework.scheduling.annotation.Scheduled(
                fixedDelayString = "${onecard.notification.worker.fixed-delay-ms:1000}")
        void schedule() {
            for (int index = 0; index < batchSize; index++) {
                executor.execute(processor::processNext);
            }
        }
    }
}
