package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.mapper.NotificationEventInboxMapper;
import java.util.UUID;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

class NotificationEventInboxServiceTest {
    private final SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
            "jdbc:h2:mem:notification_inbox_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
    private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    private NotificationEventInboxService service;

    @BeforeEach
    void setUp() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        service = new NotificationEventInboxService(new NotificationEventInboxMapper(jdbc), JsonMapper.builder().build(),
                Clock.fixed(Instant.parse("2026-12-14T06:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void acceptsEventOnceAndTreatsIdenticalDeliveryAsDuplicate() {
        NotificationEventDTO event = event("COMPLETED");

        assertThat(service.accept(event)).isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);
        assertThat(service.accept(event)).isEqualTo(NotificationEventInboxService.ProcessingResult.DUPLICATE);
        assertThat(count("notification_event_inbox")).isEqualTo(1);
        assertThat(count("notification_delivery")).isEqualTo(2);
    }

    @Test
    void marksSameEventIdWithDifferentDigestAsConflict() {
        assertThat(service.accept(event("COMPLETED"))).isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);

        assertThat(service.accept(event("FAILED")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.CONFLICT);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM notification_event_inbox "
                + "WHERE event_id = 'event-1'", String.class)).isEqualTo("MANUAL_REVIEW");
        assertThat(count("notification_delivery")).isEqualTo(2);
    }

    @Test
    void isolatesAggregateOrderingByTenantAndFlagsEventIdTenantReuse() {
        assertThat(service.accept(event("event-1", 2, "COMPLETED", "tenant-a")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);
        assertThat(service.accept(event("event-2", 1, "COMPLETED", "tenant-b")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_aggregate_checkpoint", Integer.class))
                .isEqualTo(2);
        assertThat(service.accept(event("event-1", 2, "COMPLETED", "tenant-b")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.CONFLICT);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM notification_event_inbox "
                + "WHERE event_id = 'event-1'", String.class)).isEqualTo("MANUAL_REVIEW");
    }

    @Test
    void suppressesLateEventWhenNewerAggregateVersionWasAlreadyAccepted() {
        assertThat(service.accept(event("event-2", 2, "COMPLETED")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);

        assertThat(service.accept(event("event-1", 1, "FAILED")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.SUPPRESSED);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM notification_event_inbox "
                + "WHERE event_id = 'event-1'", String.class)).isEqualTo("SUPPRESSED");
        assertThat(count("notification_delivery")).isEqualTo(2);
    }

    @Test
    void suppressesPendingDeliveriesWhenANewerAggregateVersionArrives() {
        assertThat(service.accept(event("event-1", 1, "COMPLETED")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);

        assertThat(service.accept(event("event-2", 2, "FAILED")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_delivery "
                + "WHERE delivery_status = 'SUPPRESSED'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_delivery "
                + "WHERE delivery_status = 'PENDING'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM notification_event_inbox "
                + "WHERE event_id = 'event-1'", String.class)).isEqualTo("SUPERSEDED");
    }

    @Test
    void routesConflictingEventsAtTheSameAggregateVersionToManualReview() {
        assertThat(service.accept(event("event-1", 1, "COMPLETED")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);

        assertThat(service.accept(event("event-2", 1, "FAILED")))
                .isEqualTo(NotificationEventInboxService.ProcessingResult.MANUAL_REVIEW);
        assertThat(jdbc.queryForObject("SELECT conflict_reason FROM notification_event_inbox "
                + "WHERE event_id = 'event-2'", String.class)).isEqualTo("AGGREGATE_VERSION_CONFLICT");
        assertThat(count("notification_delivery")).isEqualTo(2);
    }

    @Test
    void rejectsTamperedDigestAndUnsupportedPayloadFields() {
        NotificationEventDTO valid = event("COMPLETED");
        NotificationEventDTO tampered = new NotificationEventDTO(valid.eventId(), valid.schemaVersion(),
                valid.eventType(), valid.tenantId(), valid.aggregateType(), valid.aggregateId(),
                valid.aggregateVersion(), valid.occurredAt(), valid.traceId(), valid.recipientRef(),
                valid.templateCode(), valid.channels(), valid.payload(), "0".repeat(64));
        assertThatThrownBy(() -> service.accept(tampered)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("digest");

        NotificationEventDTO invalidPayload = new NotificationEventDTO(valid.eventId(), valid.schemaVersion(),
                valid.eventType(), valid.tenantId(), valid.aggregateType(), valid.aggregateId(),
                valid.aggregateVersion(), valid.occurredAt(), valid.traceId(), valid.recipientRef(),
                valid.templateCode(), valid.channels(), JsonMapper.builder().build().createObjectNode()
                        .put("phoneNumber", "13800000000"), "0".repeat(64));
        assertThatThrownBy(() -> service.accept(invalidPayload)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported field");
        assertThat(count("notification_event_inbox")).isZero();
    }

    @Test
    void rejectsMalformedEnvelopeBeforeWritingInboxRows() {
        NotificationEventDTO valid = event("COMPLETED");
        NotificationEventDTO unsupportedVersion = new NotificationEventDTO(valid.eventId(), 2,
                valid.eventType(), valid.tenantId(), valid.aggregateType(), valid.aggregateId(),
                valid.aggregateVersion(), valid.occurredAt(), valid.traceId(), valid.recipientRef(),
                valid.templateCode(), valid.channels(), valid.payload(), valid.payloadDigest());
        NotificationEventDTO missingPayload = new NotificationEventDTO(valid.eventId(), valid.schemaVersion(),
                valid.eventType(), valid.tenantId(), valid.aggregateType(), valid.aggregateId(),
                valid.aggregateVersion(), valid.occurredAt(), valid.traceId(), valid.recipientRef(),
                valid.templateCode(), valid.channels(), null, valid.payloadDigest());

        assertThatThrownBy(() -> service.accept(null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("event is required");
        assertThatThrownBy(() -> service.accept(unsupportedVersion)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported");
        assertThatThrownBy(() -> service.accept(missingPayload)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("payload is required");
        assertThat(count("notification_event_inbox")).isZero();
    }

    @Test
    void storesRejectedMessageDigestWithoutKeepingItsBodyAndHandlesRedelivery() {
        byte[] body = "phoneNumber=13800000000".getBytes(StandardCharsets.UTF_8);

        service.recordRejectedMessage("broker-message-1", body, "INVALID_EVENT_JSON");
        service.recordRejectedMessage("broker-message-1", body, "INVALID_EVENT_JSON");

        assertThat(count("notification_event_rejection")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT reason_code FROM notification_event_rejection "
                + "WHERE rocketmq_message_id = 'broker-message-1'", String.class)).isEqualTo("INVALID_EVENT_JSON");
        assertThat(jdbc.queryForObject("SELECT body_digest FROM notification_event_rejection "
                + "WHERE rocketmq_message_id = 'broker-message-1'", String.class)).hasSize(64);

        service.recordRejectedMessage("broker-message-1", "different body".getBytes(StandardCharsets.UTF_8),
                "INVALID_EVENT_JSON");

        assertThat(jdbc.queryForObject("SELECT reason_code FROM notification_event_rejection "
                + "WHERE rocketmq_message_id = 'broker-message-1'", String.class))
                .isEqualTo("MESSAGE_ID_CONTENT_CONFLICT");
        assertThat(jdbc.queryForObject("SELECT review_status FROM notification_event_rejection "
                + "WHERE rocketmq_message_id = 'broker-message-1'", String.class)).isEqualTo("MANUAL_REVIEW");
    }

    private NotificationEventDTO event(String status) {
        return event("event-1", 1, status);
    }

    private NotificationEventDTO event(String eventId, long aggregateVersion, String status) {
        return event(eventId, aggregateVersion, status, "tenant-a");
    }

    private NotificationEventDTO event(String eventId, long aggregateVersion, String status, String tenantId) {
        JsonMapper json = JsonMapper.builder().build();
        NotificationEventDTO event = new NotificationEventDTO(eventId, 1, NotificationEventType.CONSUMPTION_RECEIPT, tenantId,
                "CONSUMPTION", "consume-1", aggregateVersion, Instant.parse("2026-12-14T05:59:00Z"), "trace-1",
                "recipient-1", "consumption.receipt", List.of(NotificationChannel.SMS, NotificationChannel.PUSH),
                json.createObjectNode().put("status", status), "pending-digest");
        return new NotificationEventDTO(event.eventId(), event.schemaVersion(), event.eventType(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), event.occurredAt(),
                event.traceId(), event.recipientRef(), event.templateCode(), event.channels(), event.payload(),
                NotificationEventDigest.calculate(event, json));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
