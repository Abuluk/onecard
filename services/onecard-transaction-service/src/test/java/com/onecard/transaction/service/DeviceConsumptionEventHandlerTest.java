package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.mapper.DeviceConsumptionInboxMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceConsumptionEventHandlerTest {

    @Mock
    private DeviceConsumptionInboxMapper inboxMapper;

    @Mock
    private TransactionDebitService transactionService;

    private DeviceConsumptionEventHandler handler;

    @BeforeEach
    void setUp() {
        handler = new DeviceConsumptionEventHandler(JsonMapper.builder().build(), inboxMapper, transactionService);
    }

    @Test
    void validatesAndSubmitsConsumptionWithDeterministicOperationIdentity() {
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\"}";
        String body = event(payload);
        when(inboxMapper.claim(eq("33333333-3333-3333-3333-333333333333"), eq("school-a"), eq("terminal-a"),
                eq(7L), any(), eq("school-a:terminal-a:33333333-3333-3333-3333-333333333333"), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<com.onecard.account.api.dto.DebitFundsDTO> request = ArgumentCaptor.forClass(
                com.onecard.account.api.dto.DebitFundsDTO.class);
        verify(transactionService).submit(request.capture());
        org.assertj.core.api.Assertions.assertThat(request.getValue().operationId())
                .isEqualTo("school-a:terminal-a:33333333-3333-3333-3333-333333333333");
        org.assertj.core.api.Assertions.assertThat(request.getValue().sourceType()).isEqualTo("DEVICE_CONSUMPTION");
        verify(inboxMapper).processed(eq("33333333-3333-3333-3333-333333333333"), any());
    }

    @Test
    void doesNotRepeatAProcessedMessage() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}");
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.DUPLICATE);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        verify(transactionService, never()).submit(any());
    }

    @Test
    void recordsInboxFailureAndLeavesTheEventUnprocessedWhenDebitFails() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}");
        when(inboxMapper.claim(eq("33333333-3333-3333-3333-333333333333"), eq("school-a"), eq("terminal-a"),
                eq(7L), any(), eq("school-a:terminal-a:33333333-3333-3333-3333-333333333333"), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        doThrow(new IllegalStateException("transaction service unavailable"))
                .when(transactionService).submit(any());

        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unavailable");

        verify(inboxMapper).failed(eq("33333333-3333-3333-3333-333333333333"),
                eq("IllegalStateException"), any());
        verify(inboxMapper, never()).processed(any(), any());
    }

    @Test
    void rejectsAChangedPayloadDigest() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}").replace("payloadDigest\":\"", "payloadDigest\":\"a");

        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("payload digest");
        verify(inboxMapper, never()).claim(any(), any(), any(), anyLong(), any(), any(), any());
    }

    @Test
    void rejectsAnEventLargerThanTheDeviceProtocolLimit() {
        byte[] oversizedEvent = new byte[256 * 1024 + 1];

        assertThatThrownBy(() -> handler.handle(oversizedEvent))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("256 KiB");
        verify(inboxMapper, never()).claim(any(), any(), any(), anyLong(), any(), any(), any());
        verify(transactionService, never()).submit(any());
    }

    private static String event(String payload) {
        return "{\"tenantId\":\"school-a\",\"terminalId\":\"terminal-a\","
                + "\"messageId\":\"33333333-3333-3333-3333-333333333333\",\"schemaVersion\":1,"
                + "\"localSeqNo\":7,\"payloadDigest\":\"" + sha256(payload) + "\","
                + "\"issuedAt\":\"2026-11-30T00:00:00Z\",\"occurredAt\":\"2026-11-30T00:00:00Z\","
                + "\"eventType\":\"CONSUMPTION\",\"payload\":" + payload + "}";
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
