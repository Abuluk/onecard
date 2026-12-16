package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.notification.config.NotificationMetrics;
import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.dto.NotificationTemplateDTO;
import com.onecard.notification.mapper.NotificationDeliveryMapper;
import com.onecard.notification.mapper.NotificationEventInboxMapper;
import com.onecard.notification.mapper.NotificationPreferenceMapper;
import com.onecard.notification.mapper.NotificationTemplateMapper;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

class NotificationDeliveryProcessorTest {
    private SingleConnectionDataSource dataSource;
    private final JsonMapper json = JsonMapper.builder().build();
    private JdbcTemplate jdbc;
    private NotificationTemplateService templates;
    private NotificationEventInboxService inbox;
    private Clock clock;

    @BeforeEach
    void setUp() {
        dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:notification_delivery_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        clock = Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC);
        templates = new NotificationTemplateService(new NotificationTemplateMapper(jdbc, json), json, clock);
        inbox = new NotificationEventInboxService(new NotificationEventInboxMapper(jdbc), json, clock);
    }

    @Test
    void sendsWithFakeProviderAndRecordsResult() {
        templates.create(new NotificationTemplateDTO("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN",
                "状态：{{status}}", Set.of("status"), "operator-1"));
        templates.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "operator-1");
        NotificationEventDTO event = event();
        inbox.accept(event);
        NotificationProviderRegistry providers = new NotificationProviderRegistry(List.of(
                new FakeNotificationProvider(NotificationChannel.SMS, FakeNotificationProvider.Outcome.SUCCESS)));
        NotificationDeliveryProcessor processor = new NotificationDeliveryProcessor(new NotificationDeliveryMapper(jdbc, json),
                new NotificationPreferenceService(new NotificationPreferenceMapper(jdbc), clock), templates, providers,
                new NotificationRetryPolicy(3, Duration.ofMinutes(30)), clock);

        assertThat(processor.processNext()).isTrue();
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM notification_delivery", String.class))
                .isEqualTo("SENT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_provider_attempt", Integer.class)).isEqualTo(1);
    }

    @Test
    void movesPermanentProviderFailureToDeadLetter() {
        templates.create(new NotificationTemplateDTO("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN",
                "状态：{{status}}", Set.of("status"), "operator-1"));
        templates.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "operator-1");
        inbox.accept(event());
        NotificationProviderRegistry providers = new NotificationProviderRegistry(List.of(
                new FakeNotificationProvider(NotificationChannel.SMS, FakeNotificationProvider.Outcome.PERMANENT_FAILURE)));
        NotificationDeliveryProcessor processor = new NotificationDeliveryProcessor(new NotificationDeliveryMapper(jdbc, json),
                new NotificationPreferenceService(new NotificationPreferenceMapper(jdbc), clock), templates, providers,
                new NotificationRetryPolicy(3, Duration.ofMinutes(30)), clock);

        processor.processNext();

        assertThat(jdbc.queryForObject("SELECT delivery_status FROM notification_delivery", String.class))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_dead_letter", Integer.class)).isEqualTo(1);
    }

    @Test
    void retriesTemporaryProviderFailureWithoutCreatingADeadLetter() {
        templates.create(new NotificationTemplateDTO("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN",
                "状态：{{status}}", Set.of("status"), "operator-1"));
        templates.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "operator-1");
        inbox.accept(event());
        NotificationProviderRegistry providers = new NotificationProviderRegistry(List.of(
                new FakeNotificationProvider(NotificationChannel.SMS, FakeNotificationProvider.Outcome.TEMPORARY_FAILURE)));
        NotificationDeliveryProcessor processor = new NotificationDeliveryProcessor(new NotificationDeliveryMapper(jdbc, json),
                new NotificationPreferenceService(new NotificationPreferenceMapper(jdbc), clock), templates, providers,
                new NotificationRetryPolicy(3, Duration.ofMinutes(30)), clock);

        processor.processNext();

        assertThat(jdbc.queryForObject("SELECT delivery_status FROM notification_delivery", String.class))
                .isEqualTo("RETRY_WAITING");
        assertThat(jdbc.queryForObject("SELECT last_failure_code FROM notification_delivery", String.class))
                .isEqualTo("PROVIDER_TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_dead_letter", Integer.class)).isZero();
    }

    @Test
    void recordsRateLimitedProviderOutcomeForRetry() {
        templates.create(new NotificationTemplateDTO("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN",
                "状态：{{status}}", Set.of("status"), "operator-1"));
        templates.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "operator-1");
        inbox.accept(event());
        NotificationProviderRegistry providers = new NotificationProviderRegistry(List.of(
                new FakeNotificationProvider(NotificationChannel.SMS, FakeNotificationProvider.Outcome.RATE_LIMITED)));
        NotificationDeliveryProcessor processor = new NotificationDeliveryProcessor(new NotificationDeliveryMapper(jdbc, json),
                new NotificationPreferenceService(new NotificationPreferenceMapper(jdbc), clock), templates, providers,
                new NotificationRetryPolicy(3, Duration.ofMinutes(30)), clock);

        processor.processNext();

        assertThat(jdbc.queryForObject("SELECT delivery_status FROM notification_delivery", String.class))
                .isEqualTo("RATE_LIMITED");
        assertThat(jdbc.queryForObject("SELECT last_failure_code FROM notification_delivery", String.class))
                .isEqualTo("PROVIDER_RATE_LIMIT");
    }

    @Test
    void reclaimsExpiredSendingLeaseAfterWorkerRestart() {
        templates.create(new NotificationTemplateDTO("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN",
                "状态：{{status}}", Set.of("status"), "operator-1"));
        templates.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "operator-1");
        inbox.accept(event());
        String notificationId = jdbc.queryForObject("SELECT notification_id FROM notification_delivery", String.class);
        jdbc.update("UPDATE notification_delivery SET delivery_status = 'SENDING', attempt_count = 1, lease_until = ?, "
                        + "last_attempt_at = ?, update_time = ? WHERE notification_id = ?",
                Timestamp.from(clock.instant().minusSeconds(1)), Timestamp.from(clock.instant().minusSeconds(2)),
                Timestamp.from(clock.instant().minusSeconds(2)), notificationId);
        NotificationDeliveryMapper mapper = new NotificationDeliveryMapper(jdbc, json);

        var claimed = mapper.claimNext(clock.instant(), clock.instant().plusSeconds(60));

        assertThat(claimed).isNotNull();
        assertThat(claimed.attemptCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM notification_delivery", String.class))
                .isEqualTo("SENDING");
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM notification_delivery", Integer.class)).isEqualTo(2);
    }

    @Test
    void reportsDeliveryBacklogAndOpenDeadLetters() {
        templates.create(new NotificationTemplateDTO("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN",
                "状态：{{status}}", Set.of("status"), "operator-1"));
        templates.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "operator-1");
        inbox.accept(event());
        NotificationDeliveryMapper mapper = new NotificationDeliveryMapper(jdbc, json);
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        NotificationMetrics metrics = new NotificationMetrics(registry);
        NotificationBacklogMetricsPublisher publisher = new NotificationBacklogMetricsPublisher(mapper, metrics, clock);

        publisher.refresh();
        assertThat(registry.scrape())
                .contains("onecard_notification_delivery_backlog{status=\"PENDING\"} 1.0")
                .contains("onecard_notification_dead_letters_open 0.0")
                .contains("onecard_notification_delivery_oldest_pending_age_seconds 0.0");

        var work = mapper.claimNext(clock.instant(), clock.instant().plusSeconds(60));
        mapper.insertDeadLetter(work, "PROVIDER_FAILURE", "synthetic test failure", clock.instant());

        publisher.refresh();
        assertThat(registry.scrape())
                .contains("onecard_notification_delivery_backlog{status=\"SENDING\"} 1.0")
                .contains("onecard_notification_dead_letters_open 1.0");
    }

    private NotificationEventDTO event() {
        NotificationEventDTO event = new NotificationEventDTO("event-delivery", 1,
                NotificationEventType.CONSUMPTION_RECEIPT, "tenant-a", "CONSUMPTION", "consume-delivery", 1,
                Instant.parse("2026-12-15T00:00:00Z"), "trace-1", "recipient-a", "consumption.receipt",
                List.of(NotificationChannel.SMS), json.createObjectNode().put("status", "COMPLETED"), "pending");
        return new NotificationEventDTO(event.eventId(), event.schemaVersion(), event.eventType(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), event.occurredAt(), event.traceId(),
                event.recipientRef(), event.templateCode(), event.channels(), event.payload(),
                NotificationEventDigest.calculate(event, json));
    }
}
