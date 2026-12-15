package com.onecard.notification.config;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.service.FakeNotificationProvider;
import com.onecard.notification.service.NotificationProvider;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.notification.fake-provider.enabled", havingValue = "true",
        matchIfMissing = true)
public class NotificationProviderConfiguration {
    @Bean
    NotificationProvider fakeSmsProvider(
            @Value("${onecard.notification.fake-provider.outcome:SUCCESS}") String outcome) {
        return new FakeNotificationProvider(NotificationChannel.SMS, parse(outcome));
    }

    @Bean
    NotificationProvider fakePushProvider(
            @Value("${onecard.notification.fake-provider.outcome:SUCCESS}") String outcome) {
        return new FakeNotificationProvider(NotificationChannel.PUSH, parse(outcome));
    }

    @Bean
    NotificationProvider fakeTemplateProvider(
            @Value("${onecard.notification.fake-provider.outcome:SUCCESS}") String outcome) {
        return new FakeNotificationProvider(NotificationChannel.TEMPLATE, parse(outcome));
    }

    private static FakeNotificationProvider.Outcome parse(String outcome) {
        try {
            return FakeNotificationProvider.Outcome.valueOf(outcome.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Unknown fake notification provider outcome", exception);
        }
    }
}
