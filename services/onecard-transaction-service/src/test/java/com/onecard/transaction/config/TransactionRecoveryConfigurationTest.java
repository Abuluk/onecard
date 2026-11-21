package com.onecard.transaction.config;

import org.junit.jupiter.api.Test;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.mapper.OfflineTransactionMapper;
import com.onecard.transaction.service.TransactionDebitService;
import com.onecard.transaction.service.OfflineReviewService;
import com.onecard.transaction.service.TransactionRecoveryService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.mockito.Mockito.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionRecoveryConfigurationTest {
    @Test
    void enabledRecoveryCreatesItsWorkersAndBothRecoveryServices() {
        new ApplicationContextRunner().withUserConfiguration(TransactionRecoveryConfiguration.class)
                .withPropertyValues("onecard.transaction.recovery.enabled=true")
                .withBean(TransactionDebitMapper.class, () -> mock(TransactionDebitMapper.class))
                .withBean(OfflineTransactionMapper.class, () -> mock(OfflineTransactionMapper.class))
                .withBean(TransactionDebitService.class, () -> mock(TransactionDebitService.class))
                .withBean(OfflineReviewService.class, () -> mock(OfflineReviewService.class))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(TransactionRecoveryService.class);
                    assertThat(context.getBean("transactionRecoveryExecutor")).isNotNull();
                });
    }

    @Test
    void createsBoundedRecoveryScheduler() {
        var executor = new TransactionRecoveryConfiguration().transactionRecoveryExecutor(8);
        executor.initialize();
        assertThat(executor.getCorePoolSize()).isEqualTo(8);
        assertThat(executor.getThreadPoolExecutor().getQueue().remainingCapacity()).isZero();
        executor.shutdown();
    }

    @Test
    void rejectsAnUnsafeSchedulerSize() {
        assertThatThrownBy(() -> new TransactionRecoveryConfiguration().transactionRecoveryExecutor(129))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
