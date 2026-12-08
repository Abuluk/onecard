package com.onecard.transaction.service;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.entity.OfflineTransaction;
import com.onecard.transaction.entity.TransactionDebit;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransactionDebitQueryServiceTest {

    @Test
    void readsOfflineReviewStateWhenNoOnlineDebitExists() {
        TransactionDebitService online = mock(TransactionDebitService.class);
        OfflineReviewService offline = mock(OfflineReviewService.class);
        OfflineTransaction transaction = new OfflineTransaction("offline-op", "school-a", "terminal-a", 7,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("10.00"), CurrencyCode.CNY,
                3, Instant.parse("2026-12-07T00:00:00Z"), OfflineTransaction.State.NEED_REVIEW,
                "DEVICE_EVIDENCE_UNVERIFIED");
        when(online.find("offline-op")).thenReturn(null);
        when(offline.find("offline-op")).thenReturn(transaction);

        TransactionDebitVO result = new TransactionDebitQueryService(online, offline).get("offline-op");

        assertThat(result.operationId()).isEqualTo("offline-op");
        assertThat(result.state()).isEqualTo("NEED_REVIEW");
        assertThat(result.riskReason()).isEqualTo("DEVICE_EVIDENCE_UNVERIFIED");
    }

    @Test
    void readsOnlineDebitWhenNoOfflineReconciliationExists() {
        TransactionDebitService online = mock(TransactionDebitService.class);
        OfflineReviewService offline = mock(OfflineReviewService.class);
        TransactionDebit transaction = new TransactionDebit("online-op", UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("10.00"), CurrencyCode.CNY, "DEVICE_CONSUMPTION", "message-1",
                Instant.parse("2026-12-07T00:00:00Z"), TransactionDebit.State.COMPLETED, UUID.randomUUID(),
                null, TransactionDebit.AccountProtocol.COMMAND, null);
        when(online.find("online-op")).thenReturn(transaction);
        when(offline.find("online-op")).thenReturn(null);

        TransactionDebitVO result = new TransactionDebitQueryService(online, offline).get("online-op");

        assertThat(result.state()).isEqualTo("COMPLETED");
        assertThat(result.journalId()).isEqualTo(transaction.journalId());
    }

    @Test
    void prefersReservationReconciliationStateWhenAnOnlineDebitAlsoExists() {
        TransactionDebitService online = mock(TransactionDebitService.class);
        OfflineReviewService offline = mock(OfflineReviewService.class);
        TransactionDebit rejected = new TransactionDebit("online-op", UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("10.00"), CurrencyCode.CNY, "DEVICE_CONSUMPTION", "message-1",
                Instant.parse("2026-12-07T00:00:00Z"), TransactionDebit.State.REJECTED, null,
                null, TransactionDebit.AccountProtocol.COMMAND, "ACCOUNT_REJECTED");
        OfflineTransaction reconciliation = new OfflineTransaction("online-op", "school-a", "terminal-a", 7,
                UUID.randomUUID(), rejected.accountId(), rejected.cardId(), rejected.amount(), CurrencyCode.CNY,
                3, rejected.occurredAt(), OfflineTransaction.State.REJECTED_RECONCILED, null);
        when(online.find("online-op")).thenReturn(rejected);
        when(offline.find("online-op")).thenReturn(reconciliation);

        TransactionDebitVO result = new TransactionDebitQueryService(online, offline).get("online-op");

        assertThat(result.state()).isEqualTo("COMPENSATED");
        assertThat(result.accountReason()).isNull();
    }

    @Test
    void reportsNotFoundWhenNeitherOnlineNorOfflineTransactionExists() {
        TransactionDebitService online = mock(TransactionDebitService.class);
        OfflineReviewService offline = mock(OfflineReviewService.class);
        when(online.find("missing")).thenReturn(null);
        when(offline.find("missing")).thenReturn(null);

        assertThatThrownBy(() -> new TransactionDebitQueryService(online, offline).get("missing"))
                .hasMessageContaining("not found");
    }
}
