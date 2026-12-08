package com.onecard.device.service;

import com.onecard.common.result.Result;
import com.onecard.device.vo.DeviceDebitVO;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import org.junit.jupiter.api.Test;

import java.security.cert.X509Certificate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
    private final DeviceOnlineDebitService service = new DeviceOnlineDebitService(eventService, transactionClient);
    private final X509Certificate certificate = mock(X509Certificate.class);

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
