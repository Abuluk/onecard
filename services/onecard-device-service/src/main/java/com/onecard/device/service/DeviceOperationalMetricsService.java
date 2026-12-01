package com.onecard.device.service;

import com.onecard.device.mapper.DeviceHeartbeatMapper;
import com.onecard.device.mapper.DeviceOutboxMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

@Service
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "true")
public class DeviceOperationalMetricsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceOperationalMetricsService.class);

    private final DeviceHeartbeatMapper heartbeatMapper;
    private final DeviceOutboxMapper outboxMapper;
    private final Clock clock;
    private final long onlineTimeoutSeconds;
    private final AtomicLong connectedDevices = new AtomicLong();
    private final AtomicLong pendingOutboxEvents = new AtomicLong();
    private final AtomicLong manualReviewEvents = new AtomicLong();
    private final AtomicLong oldestPendingAgeSeconds = new AtomicLong();
    private final AtomicLong pendingBacklogObservedAtMillis = new AtomicLong();
    private final Timer recoveryDrain;
    private final Counter refreshFailures;

    public DeviceOperationalMetricsService(DeviceHeartbeatMapper heartbeatMapper, DeviceOutboxMapper outboxMapper,
            MeterRegistry meterRegistry, Clock clock,
            @Value("${onecard.device.connection.online-timeout-seconds:90}") long onlineTimeoutSeconds) {
        this.heartbeatMapper = heartbeatMapper;
        this.outboxMapper = outboxMapper;
        this.clock = clock;
        this.onlineTimeoutSeconds = onlineTimeoutSeconds;
        Gauge.builder("onecard_device_connected_devices", connectedDevices, AtomicLong::get)
                .description("Active registered devices with a recent heartbeat").register(meterRegistry);
        Gauge.builder("onecard_device_outbox_pending_events", pendingOutboxEvents, AtomicLong::get)
                .description("Persisted device events awaiting publication").register(meterRegistry);
        Gauge.builder("onecard_device_outbox_manual_review_events", manualReviewEvents, AtomicLong::get)
                .description("Device events awaiting manual review").register(meterRegistry);
        Gauge.builder("onecard_device_outbox_oldest_pending_age_seconds", oldestPendingAgeSeconds, AtomicLong::get)
                .description("Age of the oldest pending device event").register(meterRegistry);
        this.recoveryDrain = Timer.builder("onecard_device_outbox_recovery_drain")
                .description("Observed duration from a pending backlog to an empty outbox")
                .register(meterRegistry);
        this.refreshFailures = Counter.builder("onecard_device_operational_metrics_refresh_failures_total")
                .description("Failed refreshes of database-backed device metrics").register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${onecard.device.metrics.refresh-delay-ms:15000}",
            initialDelayString = "${onecard.device.metrics.refresh-delay-ms:15000}")
    public void refresh() {
        try {
            Instant now = clock.instant();
            long connected = heartbeatMapper.countOnlineConnections(now.minusSeconds(onlineTimeoutSeconds));
            long pending = outboxMapper.countPending();
            long manualReview = outboxMapper.countManualReview();
            Instant oldestPending = outboxMapper.oldestPendingCreatedAt();
            long oldestAge = oldestPending == null ? 0 : Math.max(0, Duration.between(oldestPending, now).toSeconds());

            recordRecoveryDrain(pending, now);
            connectedDevices.set(connected);
            pendingOutboxEvents.set(pending);
            manualReviewEvents.set(manualReview);
            oldestPendingAgeSeconds.set(oldestAge);
        } catch (RuntimeException exception) {
            refreshFailures.increment();
            LOGGER.warn("Device operational metrics refresh failed errorType={}",
                    exception.getClass().getSimpleName());
        }
    }

    private void recordRecoveryDrain(long pending, Instant now) {
        long nowMillis = now.toEpochMilli();
        if (pending > 0) {
            pendingBacklogObservedAtMillis.compareAndSet(0, nowMillis);
            return;
        }
        long startedAt = pendingBacklogObservedAtMillis.getAndSet(0);
        if (startedAt > 0) recoveryDrain.record(Duration.ofMillis(Math.max(0, nowMillis - startedAt)));
    }
}
