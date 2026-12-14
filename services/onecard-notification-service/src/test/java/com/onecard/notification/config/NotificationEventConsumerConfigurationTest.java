package com.onecard.notification.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class NotificationEventConsumerConfigurationTest {
    private final ApplicationContextRunner contexts = new ApplicationContextRunner()
            .withUserConfiguration(NotificationEventConsumerConfiguration.class);

    @Test
    void consumerRemainsDisabledWhenFeatureFlagIsFalse() {
        contexts.withPropertyValues("spring.flyway.enabled=true", "onecard.notification.consumer.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(DefaultMQPushConsumer.class));
    }

    @Test
    void consumerRemainsDisabledWhenNotificationDatabaseIsDisabled() {
        contexts.withPropertyValues("spring.flyway.enabled=false", "onecard.notification.consumer.enabled=true")
                .run(context -> assertThat(context).doesNotHaveBean(DefaultMQPushConsumer.class));
    }
}
