package com.onecard.notification.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.api.dto.NotificationEventType;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NotificationEventContractTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void keepsStableEventIdentityAndVersionedEnvelopeFields() throws Exception {
        NotificationEventDTO event = new NotificationEventDTO(
                "event-1", 1, NotificationEventType.CONSUMPTION_RECEIPT, "tenant-a", "CONSUMPTION",
                "consume-1", 4, Instant.parse("2026-12-14T06:00:00Z"), "trace-1", "recipient-1",
                "consumption.receipt", List.of(NotificationChannel.SMS, NotificationChannel.PUSH),
                mapper.readTree("{\"status\":\"COMPLETED\"}"), "pending-digest");
        event = new NotificationEventDTO(event.eventId(), event.schemaVersion(), event.eventType(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), event.occurredAt(),
                event.traceId(), event.recipientRef(), event.templateCode(), event.channels(), event.payload(),
                NotificationEventDigest.calculate(event, mapper));

        assertThat(event.eventId()).isEqualTo("event-1");
        assertThat(event.schemaVersion()).isEqualTo(1);
        assertThat(event.aggregateVersion()).isEqualTo(4);
        assertThat(event.channels()).containsExactly(NotificationChannel.SMS, NotificationChannel.PUSH);
        assertThat(event.payload().get("status").asText()).isEqualTo("COMPLETED");
        assertThat(event.payloadDigest()).hasSize(64);
    }
}
