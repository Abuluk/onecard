package com.onecard.access.service;

import com.onecard.access.api.AccessDeviceEventRequestSignature;
import com.onecard.access.mapper.DeviceEventInboxMapper;
import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceEventInboxServiceTest {

    @Mock
    private DeviceEventInboxMapper inboxMapper;

    @Mock
    private AccessSecurityAuditEventService auditService;

    private DeviceEventInboxService service;

    @BeforeEach
    void setUp() {
        service = new DeviceEventInboxService(inboxMapper, auditService, JsonMapper.builder().build(),
                Validation.buildDefaultValidatorFactory().getValidator(), java.time.Clock.systemUTC());
    }

    @Test
    void acceptsAccessEventsIntoTheAccessInbox() {
        String body = event(DeviceEventType.ACCESS, "{\"zone\":\"north\",\"result\":\"GRANTED\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.ACCEPTED);

        var result = service.accept(body.getBytes(), DeviceEventType.ACCESS);

        assertThat(result).isEqualTo(DeviceEventInboxService.Receipt.ACCEPTED);
        verify(inboxMapper).accept(any(), any(), anyString(), any(Instant.class));
    }

    @Test
    void acceptsATenantBoundEventObjectWithItsSignedBodyDigest() throws Exception {
        DeviceEventDTO request = JsonMapper.builder().build().readValue(
                event(DeviceEventType.ACCESS, "{\"zone\":\"north\",\"result\":\"GRANTED\"}"),
                DeviceEventDTO.class);
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.ACCEPTED);

        var result = service.acceptForTenant("school-a", request, DeviceEventType.ACCESS,
                AccessDeviceEventRequestSignature.bodyDigest(request));

        assertThat(result).isEqualTo(DeviceEventInboxService.Receipt.ACCEPTED);
        verify(inboxMapper).accept(any(), any(), anyString(), any(Instant.class));
    }

    @Test
    void rejectsATenantBoundEventWhenItsPathTenantDoesNotMatch() throws Exception {
        DeviceEventDTO request = JsonMapper.builder().build().readValue(
                event(DeviceEventType.ACCESS, "{\"zone\":\"north\"}"), DeviceEventDTO.class);

        assertThatThrownBy(() -> service.acceptForTenant("school-b", request, DeviceEventType.ACCESS,
                AccessDeviceEventRequestSignature.bodyDigest(request)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("request path or body");
        verify(inboxMapper, never()).accept(any(), any(), anyString(), any(Instant.class));
    }

    @Test
    void appendsAValidatedDoorAuditEventAlongsideTheGenericInboxReceipt() {
        String body = event(DeviceEventType.ACCESS,
                "{\"eventSchemaVersion\":1,\"eventId\":\"55555555-5555-5555-5555-555555555555\","
                        + "\"eventType\":\"FIRE_RELEASE\",\"outcome\":\"APPLIED\","
                        + "\"doorId\":\"door-7\",\"reasonCode\":\"FIRE_SIGNAL\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.ACCEPTED);
        when(auditService.appendDeviceEvent(anyString(), anyString(), any(), any(Instant.class), anyString(),
                anyString(), any(Instant.class))).thenReturn(AccessSecurityAuditEventMapper.Acceptance.ACCEPTED);

        var result = service.accept(body.getBytes(), DeviceEventType.ACCESS);

        assertThat(result).isEqualTo(DeviceEventInboxService.Receipt.ACCEPTED);
        verify(auditService).appendDeviceEvent(anyString(), anyString(), any(), any(Instant.class), anyString(),
                anyString(), any(Instant.class));
    }

    @Test
    void forwardsSingleUseCredentialConsumptionTimeIntoTheNormalizedAuditRecord() {
        String body = event(DeviceEventType.ACCESS,
                "{\"eventSchemaVersion\":1,\"eventId\":\"55555555-5555-5555-5555-555555555556\","
                        + "\"eventType\":\"PASSAGE_DECISION\",\"outcome\":\"ACCEPTED\","
                        + "\"doorId\":\"door-7\",\"scopeRef\":\"north-campus\","
                        + "\"subjectRef\":\"person-ref\",\"snapshotVersion\":7,"
                        + "\"credentialRef\":\"temporary-code-ref\","
                        + "\"usedAt\":\"2026-12-10T12:00:00Z\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.ACCEPTED);
        when(auditService.appendDeviceEvent(anyString(), anyString(), any(), any(Instant.class), anyString(),
                anyString(), any(Instant.class))).thenReturn(AccessSecurityAuditEventMapper.Acceptance.ACCEPTED);

        service.accept(body.getBytes(), DeviceEventType.ACCESS);

        var eventCaptor = org.mockito.ArgumentCaptor.forClass(com.onecard.device.api.dto.DoorAccessAuditEventDTO.class);
        verify(auditService).appendDeviceEvent(anyString(), anyString(), eventCaptor.capture(), any(Instant.class),
                anyString(), anyString(), any(Instant.class));
        assertThat(eventCaptor.getValue().credentialRef()).isEqualTo("temporary-code-ref");
        assertThat(eventCaptor.getValue().usedAt()).isEqualTo(Instant.parse("2026-12-10T12:00:00Z"));
    }

    @Test
    void rejectsUnsupportedFieldsInAStandardizedDoorAuditPayload() {
        String body = event(DeviceEventType.ACCESS,
                "{\"eventSchemaVersion\":1,\"eventId\":\"55555555-5555-5555-5555-555555555555\","
                        + "\"eventType\":\"REVOCATION\",\"outcome\":\"APPLIED\",\"doorId\":\"door-7\","
                        + "\"subjectRef\":\"person-ref\",\"cardNumber\":\"must-not-be-stored\"}");

        assertThatThrownBy(() -> service.accept(body.getBytes(), DeviceEventType.ACCESS))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("unsupported field");
        verify(inboxMapper, never()).accept(any(), any(), anyString(), any(Instant.class));
        verify(auditService, never()).appendDeviceEvent(anyString(), anyString(), any(), any(Instant.class),
                anyString(), anyString(), any(Instant.class));
    }

    @Test
    void treatsARepeatedBusinessAuditEventIdAsADuplicate() {
        String body = event(DeviceEventType.ACCESS,
                "{\"eventSchemaVersion\":1,\"eventId\":\"55555555-5555-5555-5555-555555555555\","
                        + "\"eventType\":\"REVOCATION\",\"outcome\":\"APPLIED\",\"doorId\":\"door-7\","
                        + "\"subjectRef\":\"person-ref\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.ACCEPTED);
        when(auditService.appendDeviceEvent(anyString(), anyString(), any(), any(Instant.class), anyString(),
                anyString(), any(Instant.class))).thenReturn(AccessSecurityAuditEventMapper.Acceptance.DUPLICATE);

        var result = service.accept(body.getBytes(), DeviceEventType.ACCESS);

        assertThat(result).isEqualTo(DeviceEventInboxService.Receipt.DUPLICATE);
    }

    @Test
    void rejectsAReusedAuditEventIdWithDifferentStoredContent() {
        String body = event(DeviceEventType.ACCESS,
                "{\"eventSchemaVersion\":1,\"eventId\":\"55555555-5555-5555-5555-555555555555\","
                        + "\"eventType\":\"REVOCATION\",\"outcome\":\"APPLIED\",\"doorId\":\"door-7\","
                        + "\"subjectRef\":\"person-ref\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.ACCEPTED);
        when(auditService.appendDeviceEvent(anyString(), anyString(), any(), any(Instant.class), anyString(),
                anyString(), any(Instant.class))).thenReturn(AccessSecurityAuditEventMapper.Acceptance.CONFLICT);

        assertThatThrownBy(() -> service.accept(body.getBytes(), DeviceEventType.ACCESS))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("audit event identity conflicts");
    }

    @Test
    void returnsDuplicateForAnAlreadyAcceptedVerificationEvent() {
        String body = event(DeviceEventType.VERIFICATION, "{\"matchId\":\"match-1\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.DUPLICATE);

        var result = service.accept(body.getBytes(), DeviceEventType.VERIFICATION);

        assertThat(result).isEqualTo(DeviceEventInboxService.Receipt.DUPLICATE);
    }

    @Test
    void treatsReorderedJsonPropertiesAsTheSameVerificationEvent() {
        String firstBody = event(DeviceEventType.VERIFICATION, "{\"matchId\":\"match-1\",\"result\":\"MATCH\"}");
        String retriedBody = event(DeviceEventType.VERIFICATION, "{\"result\":\"MATCH\",\"matchId\":\"match-1\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.ACCEPTED,
                        DeviceEventInboxMapper.Acceptance.DUPLICATE);

        var first = service.accept(firstBody.getBytes(), DeviceEventType.VERIFICATION);
        var retry = service.accept(retriedBody.getBytes(), DeviceEventType.VERIFICATION);

        assertThat(first).isEqualTo(DeviceEventInboxService.Receipt.ACCEPTED);
        assertThat(retry).isEqualTo(DeviceEventInboxService.Receipt.DUPLICATE);
    }

    @Test
    void rejectsAnEventRoutedToTheWrongTopic() {
        String body = event(DeviceEventType.VERIFICATION, "{\"matchId\":\"match-2\"}");

        assertThatThrownBy(() -> service.accept(body.getBytes(), DeviceEventType.ACCESS))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("event type");
        verify(inboxMapper, never()).accept(any(), any(), anyString(), any(Instant.class));
    }

    @Test
    void rejectsPayloadDigestMismatchBeforePersisting() {
        String payload = "{\"zone\":\"north\"}";
        String body = event(DeviceEventType.ACCESS, payload)
                .replace(sha256(canonical(payload)), "a".repeat(64));

        assertThatThrownBy(() -> service.accept(body.getBytes(), DeviceEventType.ACCESS))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("digest");
        verify(inboxMapper, never()).accept(any(), any(), anyString(), any(Instant.class));
    }

    @Test
    void rejectsConflictingMessageIdentity() {
        String body = event(DeviceEventType.ACCESS, "{\"zone\":\"north\"}");
        when(inboxMapper.accept(any(), any(), anyString(), any(Instant.class)))
                .thenReturn(DeviceEventInboxMapper.Acceptance.CONFLICT);

        assertThatThrownBy(() -> service.accept(body.getBytes(), DeviceEventType.ACCESS))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("conflicts");
    }

    private static String event(DeviceEventType type, String payload) {
        String digest = sha256(canonical(payload));
        return "{\"tenantId\":\"school-a\",\"terminalId\":\"door-a\",\"messageId\":"
                + "\"33333333-3333-3333-3333-333333333333\",\"schemaVersion\":1,\"localSeqNo\":19,"
                + "\"payloadDigest\":\"" + digest + "\",\"issuedAt\":\"2026-11-30T00:00:00Z\","
                + "\"occurredAt\":\"2026-11-30T00:00:00Z\",\"eventType\":\"" + type
                + "\",\"payload\":" + payload + "}";
    }

    private static String canonical(String payload) {
        try {
            JsonMapper mapper = JsonMapper.builder().build();
            return mapper.writeValueAsString(canonicalize(mapper.readTree(payload), mapper));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static tools.jackson.databind.JsonNode canonicalize(tools.jackson.databind.JsonNode value,
            JsonMapper mapper) {
        if (value.isObject()) {
            tools.jackson.databind.node.ObjectNode sorted = mapper.createObjectNode();
            value.properties().stream().sorted(java.util.Map.Entry.comparingByKey())
                    .forEach(field -> sorted.set(field.getKey(), canonicalize(field.getValue(), mapper)));
            return sorted;
        }
        if (value.isArray()) {
            tools.jackson.databind.node.ArrayNode array = mapper.createArrayNode();
            value.forEach(item -> array.add(canonicalize(item, mapper)));
            return array;
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
