package com.onecard.transaction.config;

import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.mapper.OfflineTransactionMapper;
import com.onecard.transaction.service.OfflineRecoveryService;
import com.onecard.transaction.service.OfflineReviewService;
import com.onecard.transaction.service.TransactionDebitService;
import com.onecard.transaction.service.TransactionRecoveryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.beans.factory.annotation.Value;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "onecard.transaction.recovery.enabled", havingValue = "true")
public class TransactionRecoveryConfiguration {
    @Bean(name = "taskScheduler", destroyMethod = "shutdown")
    ThreadPoolTaskScheduler transactionTaskScheduler(
            @Value("${onecard.transaction.recovery.scheduler-pool-size:8}") int poolSize) {
        if (poolSize < 1 || poolSize > 64) throw new IllegalArgumentException("Recovery scheduler pool size must be 1..64");
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(poolSize);
        scheduler.setThreadNamePrefix("transaction-recovery-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(30);
        return scheduler;
    }

    @Bean
    TransactionRecoveryService transactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService) {
        return new TransactionRecoveryService(mapper, debitService);
    }

    @Bean
    OfflineRecoveryService offlineRecoveryService(OfflineTransactionMapper mapper, OfflineReviewService review) {
        return new OfflineRecoveryService(mapper, review);
    }
}
