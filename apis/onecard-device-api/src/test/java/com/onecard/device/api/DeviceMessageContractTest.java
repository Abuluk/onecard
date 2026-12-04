package com.onecard.device.api;

import com.onecard.device.api.dto.DeviceCommandAckDTO;
import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandDTO;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.api.dto.DeviceCommandAvailableEvent;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.api.dto.DeviceStateChangedEvent;
import com.onecard.device.api.dto.DeviceStateSignalType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceMessageContractTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void serializesDeviceEventEnvelopeWithStableIdentityAndOpaquePayload() throws Exception {
        UUID messageId = UUID.fromString("caa57c8c-757a-4ed4-8382-57a79af02854");
        JsonNode payload = jsonMapper.readTree("{\"transactionRef\":\"receipt-123\"}");
        DeviceEventDTO event = new DeviceEventDTO("school-a", "terminal-01", messageId, 1, 42,
                "a".repeat(64), Instant.parse("2026-11-27T01:59:00Z"),
                Instant.parse("2026-11-27T02:00:00Z"), DeviceEventType.CONSUMPTION, payload);

        JsonNode serialized = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertThat(serialized.path("messageId").asString()).isEqualTo(messageId.toString());
        assertThat(serialized.path("tenantId").asString()).isEqualTo("school-a");
        assertThat(serialized.path("terminalId").asString()).isEqualTo("terminal-01");
        assertThat(serialized.path("localSeqNo").asLong()).isEqualTo(42);
        assertThat(serialized.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(serialized.path("payloadDigest").asString()).isEqualTo("a".repeat(64));
        assertThat(serialized.path("eventType").asString()).isEqualTo("CONSUMPTION");
        assertThat(serialized.path("payload").path("transactionRef").asString()).isEqualTo("receipt-123");
    }

    @Test
    void serializesCommandStatusAndAcknowledgementWithoutConflatingDeliveryWithBusinessResult() throws Exception {
        UUID commandId = UUID.fromString("ae8772ae-ce60-490f-b1db-26c90220bcfd");
        JsonNode payload = jsonMapper.readTree("{\"brightness\":40}");
        DeviceCommandDTO command = new DeviceCommandDTO(commandId, "school-a", "terminal-01", "SET_DISPLAY", 3,
                12L, Instant.parse("2026-11-27T03:00:00Z"), "b".repeat(64), payload);
        DeviceCommandAckDTO acknowledgement = new DeviceCommandAckDTO(commandId, "school-a", "terminal-01", 3,
                DeviceCommandAckResult.APPLIED, "c".repeat(64), jsonMapper.readTree("{\"applied\":true}"),
                Instant.parse("2026-11-27T02:01:00Z"));

        JsonNode commandJson = jsonMapper.readTree(jsonMapper.writeValueAsString(command));
        JsonNode acknowledgementJson = jsonMapper.readTree(jsonMapper.writeValueAsString(acknowledgement));

        assertThat(commandJson.path("commandId").asString()).isEqualTo(commandId.toString());
        assertThat(commandJson.path("expectedShadowVersion").asLong()).isEqualTo(12);
        assertThat(acknowledgementJson.path("result").asString()).isEqualTo("APPLIED");
        assertThat(DeviceCommandStatus.values()).containsExactly(DeviceCommandStatus.PENDING,
                DeviceCommandStatus.DISPATCHING, DeviceCommandStatus.DELIVERED, DeviceCommandStatus.AWAITING_ACK,
                DeviceCommandStatus.ACKNOWLEDGED, DeviceCommandStatus.RETRY_WAIT, DeviceCommandStatus.CANCELLED,
                DeviceCommandStatus.EXPIRED, DeviceCommandStatus.FAILED, DeviceCommandStatus.DEAD_LETTERED);
    }

    @Test
    void serializesCommandNotificationWithoutEmbeddingTheCommandPayload() throws Exception {
        UUID commandId = UUID.fromString("ae8772ae-ce60-490f-b1db-26c90220bcfd");
        UUID eventId = UUID.fromString("9f8f8343-60a7-4860-a02c-90b804c24428");
        DeviceCommandAvailableEvent event = new DeviceCommandAvailableEvent(eventId, commandId, "school-a",
                "terminal-01", commandId, 3, 12L, Instant.parse("2026-11-27T03:00:00Z"),
                "b".repeat(64), Instant.parse("2026-11-27T02:00:00Z"), 1);

        JsonNode serialized = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertThat(serialized.path("commandId").asString()).isEqualTo(commandId.toString());
        assertThat(serialized.path("commandVersion").asLong()).isEqualTo(3);
        assertThat(serialized.has("payload")).isFalse();
        assertThat(serialized.path("payloadDigest").asString()).isEqualTo("b".repeat(64));
    }

    @Test
    void serializesDeviceStateSignalsWithExplicitKindAndVersion() throws Exception {
        DeviceStateChangedEvent event = new DeviceStateChangedEvent(UUID.randomUUID(), UUID.randomUUID(), "school-a",
                "terminal-01", DeviceStateSignalType.DESIRED_SHADOW_UPDATED, 4, "d".repeat(64),
                Instant.parse("2026-11-27T02:00:00Z"), 1);

        JsonNode serialized = jsonMapper.readTree(jsonMapper.writeValueAsString(event));

        assertThat(serialized.path("signalType").asString()).isEqualTo("DESIRED_SHADOW_UPDATED");
        assertThat(serialized.path("stateVersion").asLong()).isEqualTo(4);
        assertThat(serialized.path("stateDigest").asString()).isEqualTo("d".repeat(64));
    }
}
