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
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.beans.factory.annotation.Value;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "onecard.transaction.recovery.enabled", havingValue = "true")
public class TransactionRecoveryConfiguration {
    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskExecutor transactionRecoveryExecutor(
            @Value("${onecard.transaction.recovery.worker-count:8}") int poolSize) {
        if (poolSize < 1 || poolSize > 128) throw new IllegalArgumentException("Recovery worker count must be 1..128");
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(poolSize);
        executor.setMaxPoolSize(poolSize);
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("transaction-recovery-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }

    @Bean
    TransactionRecoveryService transactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService,
            ThreadPoolTaskExecutor transactionRecoveryExecutor,
            @Value("${onecard.transaction.recovery.worker-count:8}") int workerCount) {
        return new TransactionRecoveryService(mapper, debitService, java.time.Clock.systemUTC(), transactionRecoveryExecutor,
                workerCount);
    }

    @Bean
    OfflineRecoveryService offlineRecoveryService(OfflineTransactionMapper mapper, OfflineReviewService review) {
        return new OfflineRecoveryService(mapper, review);
    }
}
