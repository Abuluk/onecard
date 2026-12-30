package com.onecard.device.service;

import com.onecard.common.result.Result;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.vo.DeviceDebitVO;
import com.onecard.device.api.dto.DeviceEventType;
import feign.FeignException;
import feign.Request;
import feign.Response;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import org.junit.jupiter.api.Test;

import java.security.cert.X509Certificate;
import java.util.UUID;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeviceOnlineDebitServiceTest {

    private static final String TENANT_ID = "school-a";
    private static final String TERMINAL_ID = "counter-1";
    private static final UUID MESSAGE_ID = UUID.fromString("caa57c8c-757a-4ed4-8382-57a79af02854");
    private static final long LOCAL_SEQUENCE = 7;
    private static final String OPERATION_ID = TENANT_ID + ":" + TERMINAL_ID + ":" + MESSAGE_ID;

    private final DeviceEventService eventService = mock(DeviceEventService.class);
    private final TransactionServiceClient transactionClient = mock(TransactionServiceClient.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final DeviceOnlineDebitService service = new DeviceOnlineDebitService(eventService, transactionClient, json);
    private final X509Certificate certificate = mock(X509Certificate.class);

    @Test
    void reportsADeterministicVoucherRejectionAsATerminalOutcome() {
        var request = Request.create(Request.HttpMethod.POST, "http://transaction.test/device-consumptions",
                Map.of(), new byte[0], StandardCharsets.UTF_8, null);
        var error = FeignException.errorStatus("submit", Response.builder().request(request)
                .status(400).headers(Map.of()).body("{\"code\":\"VOUCHER_NOT_APPLICABLE\"}", StandardCharsets.UTF_8).build());
        when(transactionClient.submitDeviceConsumption(any())).thenThrow(error);
        var payload = json.createObjectNode().put("voucherClaimId", UUID.randomUUID().toString());
        var submission = new SubmitDeviceEventDTO(MESSAGE_ID, 1, LOCAL_SEQUENCE, "a".repeat(64),
                Instant.now(), Instant.now(), DeviceEventType.CONSUMPTION, payload);
        DeviceDebitVO result = service.submit(TENANT_ID, TERMINAL_ID, submission,
                new byte[0], "nonce", "signature", certificate);
        assertThat(result.operationId()).isEqualTo(OPERATION_ID);
        assertThat(result.state()).isEqualTo("REJECTED");
        assertThat(result.accountReason()).isEqualTo("VOUCHER_NOT_APPLICABLE");
    }

    @Test
    void keepsTerminalBlockedWhileAnOfflineReplayIsOnlyStoredByTheDeviceService() {
        when(eventService.hasOfflineConsumptionEvent(TENANT_ID, TERMINAL_ID, MESSAGE_ID)).thenReturn(true);
        when(transactionClient.getDebit(OPERATION_ID)).thenReturn(Result.success(
                new TransactionDebitVO(OPERATION_ID, "COMPLETED", UUID.randomUUID(), "RISK_PASS", null)));

        DeviceDebitVO status = service.getStatus(TENANT_ID, TERMINAL_ID, MESSAGE_ID, LOCAL_SEQUENCE,
                new byte[0], "nonce", "signature", certificate, "/status");

        assertThat(status.state()).isEqualTo("PROCESSING");
        assertThat(status.accountReason()).isEqualTo("OFFLINE_RECONCILIATION_PENDING");
        verify(eventService).verifyDebitStatusIdentity(TENANT_ID, TERMINAL_ID, MESSAGE_ID, LOCAL_SEQUENCE,
                new byte[0], "nonce", "signature", certificate, "/status");
    }

    @Test
    void completesTheOfflineRecoveryBarrierOnlyAfterTransactionServiceReconcilesTheReservation() {
        when(eventService.hasOfflineConsumptionEvent(TENANT_ID, TERMINAL_ID, MESSAGE_ID)).thenReturn(true);
        when(transactionClient.getDebit(OPERATION_ID)).thenReturn(Result.success(
                new TransactionDebitVO(OPERATION_ID, "COMPLETED", null, "RISK_PASS", null)));

        DeviceDebitVO status = service.getStatus(TENANT_ID, TERMINAL_ID, MESSAGE_ID, LOCAL_SEQUENCE,
                new byte[0], "nonce", "signature", certificate, "/status");

        assertThat(status.state()).isEqualTo("COMPLETED");
        assertThat(status.journalId()).isNull();
    }

    @Test
    void preservesAnOnlineCompletionWhenNoOfflineReplayWasSubmitted() {
        when(eventService.hasOfflineConsumptionEvent(TENANT_ID, TERMINAL_ID, MESSAGE_ID)).thenReturn(false);
        UUID journalId = UUID.randomUUID();
        when(transactionClient.getDebit(OPERATION_ID)).thenReturn(Result.success(
                new TransactionDebitVO(OPERATION_ID, "COMPLETED", journalId, "RISK_PASS", null)));

        DeviceDebitVO status = service.getStatus(TENANT_ID, TERMINAL_ID, MESSAGE_ID, LOCAL_SEQUENCE,
                new byte[0], "nonce", "signature", certificate, "/status");

        assertThat(status.state()).isEqualTo("COMPLETED");
        assertThat(status.journalId()).isEqualTo(journalId);
    }
}
