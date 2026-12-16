package com.onecard.transaction.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionNotificationOutboxConfigurationTest {
    @Test
    void enablesRelayWithTheTransactionNotificationOutboxProperty() {
        ConditionalOnProperty condition = TransactionNotificationOutboxConfiguration.class
                .getAnnotation(ConditionalOnProperty.class);

        assertThat(condition.name()).containsExactly("onecard.transaction.notification.outbox.enabled");
        assertThat(condition.havingValue()).isEqualTo("true");
    }
}
