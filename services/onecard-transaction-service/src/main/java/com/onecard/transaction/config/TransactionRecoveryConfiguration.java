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

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "onecard.transaction.recovery.enabled", havingValue = "true")
public class TransactionRecoveryConfiguration {
    @Bean
    TransactionRecoveryService transactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService) {
        return new TransactionRecoveryService(mapper, debitService);
    }

    @Bean
    OfflineRecoveryService offlineRecoveryService(OfflineTransactionMapper mapper, OfflineReviewService review) {
        return new OfflineRecoveryService(mapper, review);
    }
}
