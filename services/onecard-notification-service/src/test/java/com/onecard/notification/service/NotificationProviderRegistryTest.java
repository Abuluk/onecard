package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.onecard.notification.api.dto.NotificationChannel;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class NotificationProviderRegistryTest {
    @Test
    void appliesTheConfiguredProviderProfileAndRateLimitPerChannel() {
        AtomicReference<NotificationProviderRequest> providerRequest = new AtomicReference<>();
        NotificationProvider provider = successfulProvider(NotificationChannel.SMS, "fake", providerRequest);
        NotificationProviderRegistry registry = new NotificationProviderRegistry(List.of(provider), Map.of(
                NotificationChannel.SMS,
                new NotificationProviderProfile("fake-sms-test", "fake", true, 2, 1,
                        Duration.ofMillis(100), Duration.ofSeconds(1))));

        NotificationProvider configured = registry.require(NotificationChannel.SMS);
        NotificationProviderResult first = configured.send(request());
        NotificationProviderResult limited = configured.send(request());

        assertThat(registry.profileName(NotificationChannel.SMS)).isEqualTo("fake-sms-test");
        assertThat(first.outcome()).isEqualTo(NotificationProviderResult.Outcome.SUCCESS);
        assertThat(limited.outcome()).isEqualTo(NotificationProviderResult.Outcome.RATE_LIMITED);
        assertThat(limited.failureCode()).isEqualTo("PROVIDER_RATE_LIMIT");
        assertThat(providerRequest.get().connectTimeout()).isEqualTo(Duration.ofMillis(100));
        assertThat(providerRequest.get().readTimeout()).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void returnsUnknownWhenTheProviderExceedsItsConfiguredTimeout() {
        NotificationProvider slowProvider = new NotificationProvider() {
            @Override
            public NotificationChannel channel() {
                return NotificationChannel.SMS;
            }

            @Override
            public String profileName() {
                return "fake";
            }

            @Override
            public NotificationProviderResult send(NotificationProviderRequest request) {
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return new NotificationProviderResult(NotificationProviderResult.Outcome.SUCCESS,
                        "ACCEPTED", null, null);
            }
        };
        NotificationProviderRegistry registry = new NotificationProviderRegistry(List.of(slowProvider), Map.of(
                NotificationChannel.SMS,
                new NotificationProviderProfile("slow-sms", "fake", true, 1, 0,
                        Duration.ofMillis(100), Duration.ofMillis(25))));

        NotificationProviderResult result = registry.require(NotificationChannel.SMS).send(request());

        assertThat(result.outcome()).isEqualTo(NotificationProviderResult.Outcome.UNKNOWN);
        assertThat(result.failureCode()).isEqualTo("PROVIDER_TIMEOUT");
    }

    @Test
    void enforcesConfiguredConcurrencyWithoutStartingAnotherProviderCall() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        NotificationProvider provider = new NotificationProvider() {
            @Override
            public NotificationChannel channel() {
                return NotificationChannel.SMS;
            }

            @Override
            public String profileName() {
                return "fake";
            }

            @Override
            public NotificationProviderResult send(NotificationProviderRequest request) {
                started.countDown();
                try {
                    release.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return new NotificationProviderResult(NotificationProviderResult.Outcome.SUCCESS,
                        "ACCEPTED", null, null);
            }
        };
        NotificationProviderRegistry registry = new NotificationProviderRegistry(List.of(provider), Map.of(
                NotificationChannel.SMS,
                new NotificationProviderProfile("constrained-sms", "fake", true, 1, 0,
                        Duration.ofMillis(100), Duration.ofSeconds(2))));
        var executor = Executors.newSingleThreadExecutor();
        try {
            var first = executor.submit(() -> registry.require(NotificationChannel.SMS).send(request()));
            assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();

            NotificationProviderResult limited = registry.require(NotificationChannel.SMS).send(request());

            assertThat(limited.outcome()).isEqualTo(NotificationProviderResult.Outcome.RATE_LIMITED);
            assertThat(limited.failureCode()).isEqualTo("PROVIDER_CONCURRENCY_LIMIT");
            release.countDown();
            assertThat(first.get(1, TimeUnit.SECONDS).outcome()).isEqualTo(NotificationProviderResult.Outcome.SUCCESS);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void keepsUnregisteredProviderTypesDisabled() {
        NotificationProvider provider = successfulProvider(NotificationChannel.SMS, "fake", new AtomicReference<>());
        NotificationProviderRegistry registry = new NotificationProviderRegistry(List.of(provider), Map.of(
                NotificationChannel.SMS,
                new NotificationProviderProfile("sms-vendor", "unregistered-vendor", true, 1, 0,
                        Duration.ofMillis(100), Duration.ofSeconds(1))));

        assertThatThrownBy(() -> registry.require(NotificationChannel.SMS))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("not configured");
    }

    private static NotificationProvider successfulProvider(NotificationChannel channel, String providerName,
            AtomicReference<NotificationProviderRequest> lastRequest) {
        return new NotificationProvider() {
            @Override
            public NotificationChannel channel() {
                return channel;
            }

            @Override
            public String profileName() {
                return providerName;
            }

            @Override
            public NotificationProviderResult send(NotificationProviderRequest request) {
                lastRequest.set(request);
                return new NotificationProviderResult(NotificationProviderResult.Outcome.SUCCESS,
                        "ACCEPTED", null, null);
            }
        };
    }

    private static NotificationProviderRequest request() {
        return new NotificationProviderRequest(UUID.randomUUID(), "opaque-recipient", NotificationChannel.SMS,
                "body", "digest");
    }
}
