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
            @Value("${onecard.notification.worker.batch-size:16}") int poolSize) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(Math.max(1, Math.min(poolSize, 32)));
        executor.setMaxPoolSize(Math.max(1, Math.min(poolSize, 32)));
        executor.setQueueCapacity(Math.max(1, poolSize * 4));
        executor.setThreadNamePrefix("notification-sender-");
        executor.initialize();
        return executor;
    }

    @Bean
    @ConditionalOnProperty(name = "onecard.notification.worker.enabled", havingValue = "true")
    NotificationDeliveryScheduler notificationDeliveryScheduler(NotificationDeliveryProcessor processor, Executor notificationSenderExecutor) {
        return new NotificationDeliveryScheduler(processor, notificationSenderExecutor);
    }

    static final class NotificationDeliveryScheduler {
        private final NotificationDeliveryProcessor processor;
        private final Executor executor;

        NotificationDeliveryScheduler(NotificationDeliveryProcessor processor, Executor executor) {
            this.processor = processor;
            this.executor = executor;
        }

        @org.springframework.scheduling.annotation.Scheduled(
                fixedDelayString = "${onecard.notification.worker.fixed-delay-ms:1000}")
        void schedule() {
            executor.execute(processor::processNext);
        }
    }
}
