package com.onecard.device.service;

import com.onecard.access.api.AccessDeviceEventApi;
import com.onecard.access.api.dto.DeviceAccessEventReceiptVO;
import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.entity.DeviceOutboxType;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceOutboxMapper.Pending;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeviceAccessEventOutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-22T07:00:00Z");
    private static final UUID MESSAGE_ID = UUID.fromString("d2ec7d7e-4454-423c-9df2-fb4de33b9bf9");

    private DeviceOutboxMapper mapper;
    private AccessDeviceEventApi accessApi;
    private Pending pending;
    private DeviceAccessEventOutboxRelay relay;

    @BeforeEach
    void setUp() {
        mapper = mock(DeviceOutboxMapper.class);
        accessApi = mock(AccessDeviceEventApi.class);
        DeviceOutboxEvent event = new DeviceOutboxEvent(UUID.randomUUID(), "default", "sim-access-controller-01",
                MESSAGE_ID, 1, DeviceOutboxType.ACCESS, 1, eventJson(), NOW);
        pending = new Pending(event, 0);
        relay = new DeviceAccessEventOutboxRelay(mapper, accessApi, JsonMapper.builder().build(),
                Clock.fixed(NOW, ZoneOffset.UTC), 25, 20, "test-secret");
        when(mapper.pendingAccess(25, NOW)).thenReturn(List.of(pending));
        when(mapper.claim(pending, NOW, 60)).thenReturn(true);
    }

    @Test
    void marksAnAcceptedAccessEventPublishedAfterTheAccessServiceConfirmsIt() throws Exception {
        when(accessApi.ingestDeviceAccessEvent("default", "1797922800", bodyDigest(), signature(), event()))
                .thenReturn(
                Result.success(new DeviceAccessEventReceiptVO(MESSAGE_ID, "ACCEPTED")));
        when(mapper.published(pending, NOW)).thenReturn(true);

        relay.forwardPendingAccessEvents();

        verify(mapper).published(pending, NOW);
    }

    @Test
    void schedulesRetryWhenTheAccessServiceIsUnavailable() throws Exception {
        when(accessApi.ingestDeviceAccessEvent("default", "1797922800", bodyDigest(), signature(), event()))
                .thenReturn(
                Result.failure("ACCESS_SERVICE_UNAVAILABLE", "Door event ingestion is unavailable"));
        when(mapper.failed(pending, NOW, 1, "PENDING", IllegalStateException.class.getSimpleName()))
                .thenReturn(true);

        relay.forwardPendingAccessEvents();

        verify(mapper).failed(pending, NOW, 1, "PENDING", IllegalStateException.class.getSimpleName());
    }

    private static DeviceEventDTO event() throws Exception {
        return JsonMapper.builder().build().readValue(eventJson(), DeviceEventDTO.class);
    }

    private static String bodyDigest() throws Exception {
        return com.onecard.access.api.AccessDeviceEventRequestSignature.bodyDigest(event());
    }

    private static String signature() throws Exception {
        return com.onecard.access.api.AccessDeviceEventRequestSignature.sign("test-secret", "1797922800", "POST",
                "/api/access/internal/v1/tenants/default/device-events", bodyDigest());
    }

    private static String eventJson() {
        return "{\"tenantId\":\"default\",\"terminalId\":\"sim-access-controller-01\","
                + "\"messageId\":\"" + MESSAGE_ID + "\",\"schemaVersion\":1,\"localSeqNo\":1,"
                + "\"payloadDigest\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
                + "\"issuedAt\":\"2026-12-22T07:00:00Z\",\"occurredAt\":\"2026-12-22T07:00:00Z\","
                + "\"eventType\":\"ACCESS\",\"payload\":{}}";
    }
}
