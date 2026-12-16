package com.onecard.notification.service;

import com.onecard.common.exception.BizException;
import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.config.NotificationProviderProperties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class NotificationProviderRegistry {
    private final Map<NotificationChannel, ConfiguredProvider> providers;
    private final Map<NotificationChannel, NotificationProviderProfile> profiles;

    @Autowired
    public NotificationProviderRegistry(List<NotificationProvider> providers, NotificationProviderProperties properties) {
        this(providers, properties.profiles());
    }

    public NotificationProviderRegistry(List<NotificationProvider> providers) {
        this(providers, defaultProfiles());
    }

    NotificationProviderRegistry(List<NotificationProvider> providers,
            Map<NotificationChannel, NotificationProviderProfile> profiles) {
        this.profiles = Map.copyOf(profiles);
        EnumMap<NotificationChannel, ConfiguredProvider> mapped = new EnumMap<>(NotificationChannel.class);
        providers.forEach(provider -> {
            NotificationProviderProfile profile = this.profiles.get(provider.channel());
            if (profile != null && profile.enabled() && profile.provider().equals(provider.profileName())) {
                mapped.put(provider.channel(), new ConfiguredProvider(provider, profile));
            }
        });
        this.providers = Map.copyOf(mapped);
    }

    public NotificationProvider require(NotificationChannel channel) {
        NotificationProvider provider = providers.get(channel);
        if (provider == null) throw new BizException("PROVIDER_NOT_CONFIGURED", "Notification provider is not configured");
        return provider;
    }

    public String profileName(NotificationChannel channel) {
        ConfiguredProvider provider = providers.get(channel);
        if (provider == null) throw new BizException("PROVIDER_NOT_CONFIGURED", "Notification provider is not configured");
        return provider.profile.name();
    }

    private static Map<NotificationChannel, NotificationProviderProfile> defaultProfiles() {
        EnumMap<NotificationChannel, NotificationProviderProfile> result = new EnumMap<>(NotificationChannel.class);
        for (NotificationChannel channel : NotificationChannel.values()) {
            result.put(channel, new NotificationProviderProfile("fake", "fake", true, 8, 0,
                    java.time.Duration.ofSeconds(1), java.time.Duration.ofSeconds(5)));
        }
        return result;
    }

    private static final class ConfiguredProvider implements NotificationProvider {
        private final NotificationProvider delegate;
        private final NotificationProviderProfile profile;
        private final Semaphore concurrency;
        private final long requestIntervalNanos;
        private final AtomicLong nextRequestNanos = new AtomicLong(Long.MIN_VALUE);

        private ConfiguredProvider(NotificationProvider delegate, NotificationProviderProfile profile) {
            this.delegate = delegate;
            this.profile = profile;
            this.concurrency = new Semaphore(profile.maxConcurrentRequests());
            this.requestIntervalNanos = profile.maxRequestsPerSecond() == 0 ? 0
                    : TimeUnit.SECONDS.toNanos(1) / profile.maxRequestsPerSecond();
        }

        @Override
        public NotificationChannel channel() {
            return delegate.channel();
        }

        @Override
        public String profileName() {
            return profile.name();
        }

        @Override
        public NotificationProviderResult send(NotificationProviderRequest request) {
            if (!concurrency.tryAcquire()) return limited("PROVIDER_CONCURRENCY_LIMIT");
            if (!acquireRatePermit()) {
                concurrency.release();
                return limited("PROVIDER_RATE_LIMIT");
            }
            return sendWithTimeout(request);
        }

        private boolean acquireRatePermit() {
            if (requestIntervalNanos == 0) return true;
            while (true) {
                long now = System.nanoTime();
                long next = nextRequestNanos.get();
                if (now < next) return false;
                if (nextRequestNanos.compareAndSet(next, now + requestIntervalNanos)) return true;
            }
        }

        private NotificationProviderResult sendWithTimeout(NotificationProviderRequest request) {
            NotificationProviderRequest configuredRequest = request.withTimeouts(profile.connectTimeout(),
                    profile.readTimeout());
            FutureTask<NotificationProviderResult> task = new FutureTask<>(() -> {
                try {
                    return delegate.send(configuredRequest);
                } finally {
                    concurrency.release();
                }
            });
            try {
                Thread.ofVirtual().name("notification-provider-" + channel().name().toLowerCase()).start(task);
            } catch (RuntimeException startFailure) {
                concurrency.release();
                throw startFailure;
            }
            try {
                return task.get(profile.readTimeout().toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException timeout) {
                task.cancel(true);
                return new NotificationProviderResult(NotificationProviderResult.Outcome.UNKNOWN, "UNKNOWN",
                        "PROVIDER_TIMEOUT", null);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                task.cancel(true);
                return new NotificationProviderResult(NotificationProviderResult.Outcome.UNKNOWN, "UNKNOWN",
                        "PROVIDER_INTERRUPTED", null);
            } catch (ExecutionException failure) {
                Throwable cause = failure.getCause();
                if (cause instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException("Notification provider failed", cause);
            }
        }

        private static NotificationProviderResult limited(String failureCode) {
            return new NotificationProviderResult(NotificationProviderResult.Outcome.RATE_LIMITED,
                    "RATE_LIMITED", failureCode, null);
        }
    }
}
