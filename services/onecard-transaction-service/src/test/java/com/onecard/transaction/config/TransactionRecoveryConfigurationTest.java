package com.onecard.transaction.config;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionRecoveryConfigurationTest {
    @Test
    void createsBoundedRecoveryScheduler() {
        var scheduler = new TransactionRecoveryConfiguration().transactionTaskScheduler(8);
        assertThat(scheduler.getPoolSize()).isEqualTo(8);
        scheduler.shutdown();
    }

    @Test
    void rejectsAnUnsafeSchedulerSize() {
        assertThatThrownBy(() -> new TransactionRecoveryConfiguration().transactionTaskScheduler(65))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
