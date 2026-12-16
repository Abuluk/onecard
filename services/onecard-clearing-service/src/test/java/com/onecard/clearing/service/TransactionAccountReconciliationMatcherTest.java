package com.onecard.clearing.service;

import com.onecard.account.api.dto.AccountJournalLineVO;
import com.onecard.account.api.dto.AccountJournalSnapshotVO;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.transaction.api.dto.TransactionCurrencyCode;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionAccountReconciliationMatcherTest {
    private static final UUID ACCOUNT_ID = UUID.randomUUID();
    private static final UUID JOURNAL_ID = UUID.randomUUID();
    private final TransactionAccountReconciliationMatcher matcher = new TransactionAccountReconciliationMatcher();

    @Test
    void matchesOnlineOperationsAndChecksJournalBalanceAndAmount() {
        var transaction = transaction("operation-1", TransactionReconciliationType.DEBIT, "COMPLETED", JOURNAL_ID,
                "3.25", null, null, null);
        var journal = journal("operation-1", JOURNAL_ID, "3.25", "3.25");

        assertThat(matcher.reconcile(List.of(transaction), List.of(journal), Set.of()).differences()).isEmpty();

        var mismatch = transaction("operation-1", TransactionReconciliationType.DEBIT, "COMPLETED", JOURNAL_ID,
                "4.25", null, null, null);
        assertThat(matcher.reconcile(List.of(mismatch), List.of(journal), Set.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("TRANSACTION_ACCOUNT_AMOUNT_MISMATCH");
    }

    @Test
    void classifiesMissingOfflineEvidenceDuplicateTerminalMessageAndNonFinalState() {
        UUID messageId = UUID.randomUUID();
        var first = transaction("offline-1", TransactionReconciliationType.OFFLINE_CONSUMPTION, "POSTED", null,
                "2.00", "tenant-a", "terminal-a", messageId);
        var duplicate = transaction("offline-2", TransactionReconciliationType.OFFLINE_CONSUMPTION, "POSTED", null,
                "2.00", "tenant-a", "terminal-a", messageId);
        var pending = transaction("pending-1", TransactionReconciliationType.DEBIT, "DEBIT_UNKNOWN", null,
                "2.00", null, null, null);

        assertThat(matcher.reconcile(List.of(first, duplicate, pending), List.of(), Set.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder("OFFLINE_ACCOUNT_JOURNAL_MISSING", "DUPLICATE_TERMINAL_SEQUENCE",
                        "DUPLICATE_DEVICE_MESSAGE", "OFFLINE_ACCOUNT_JOURNAL_MISSING", "TRANSACTION_STATE_NOT_FINAL");
    }

    @Test
    void classifiesUnmatchedOwnedJournalOperationsAndSkipsKnownPaymentAndReservationEntries() {
        var debit = journal("orphan-debit", UUID.randomUUID(), AccountOperationType.DEBIT, "DEVICE_CONSUMPTION");
        var settlement = journal("orphan-settlement", UUID.randomUUID(),
                AccountOperationType.RESERVATION_SETTLEMENT, "DEVICE_CONSUMPTION");
        var unbalancedDebit = journal("orphan-unbalanced", UUID.randomUUID(), "2.00", "1.00",
                AccountOperationType.DEBIT, "DEVICE_CONSUMPTION");
        var paymentCredit = journal("payment-credit", UUID.randomUUID(), AccountOperationType.CREDIT, "PAYMENT_CHANNEL");
        var paymentReversal = journal("payment-reversal", UUID.randomUUID(),
                AccountOperationType.CREDIT_REVERSAL, "PAYMENT_REFUND");
        var unmatchedPaymentCredit = journal("unmatched-payment-credit", UUID.randomUUID(),
                AccountOperationType.CREDIT, "PAYMENT_CHANNEL");
        var unmatchedPaymentReversal = journal("unmatched-payment-reversal", UUID.randomUUID(),
                AccountOperationType.CREDIT_REVERSAL, "PAYMENT_REFUND");
        var reservation = journal("reservation", UUID.randomUUID(), AccountOperationType.RESERVATION, "DEVICE");
        var release = journal("reservation-release", UUID.randomUUID(), AccountOperationType.RESERVATION_RELEASE, "DEVICE");

        assertThat(matcher.reconcile(List.of(), List.of(debit, settlement, unbalancedDebit, paymentCredit, paymentReversal,
                unmatchedPaymentCredit, unmatchedPaymentReversal, reservation, release),
                Set.of(paymentCredit.operationId(), paymentReversal.operationId())).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder("ACCOUNT_JOURNAL_WITHOUT_TRANSACTION",
                        "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION", "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION",
                        "ACCOUNT_JOURNAL_UNBALANCED", "PAYMENT_ACCOUNT_JOURNAL_WITHOUT_PAYMENT",
                        "PAYMENT_REVERSAL_JOURNAL_WITHOUT_REFUND");
    }

    @Test
    void matchesOfflineReviewSettlementByJournalIdWithoutReportingItAsAnOrphan() {
        UUID settlementJournalId = UUID.randomUUID();
        var offline = transaction("offline-operation", TransactionReconciliationType.OFFLINE_CONSUMPTION,
                "POSTED", settlementJournalId, "2.00", "tenant-a", "terminal-a", UUID.randomUUID());
        var settlement = journal("review-settlement", settlementJournalId, AccountOperationType.RESERVATION_SETTLEMENT,
                "DEVICE_CONSUMPTION");

        assertThat(matcher.reconcile(List.of(offline), List.of(settlement), Set.of()).differences()).isEmpty();
    }

    private static TransactionReconciliationSnapshotVO transaction(String operationId,
            TransactionReconciliationType type, String state, UUID journalId, String amount,
            String tenantId, String terminalId, UUID messageId) {
        return new TransactionReconciliationSnapshotVO(type, operationId, ACCOUNT_ID, UUID.randomUUID(),
                new BigDecimal(amount), TransactionCurrencyCode.CNY, "TEST", operationId, state, journalId,
                Instant.parse("2026-12-12T08:00:00Z"), Instant.parse("2026-12-12T08:01:00Z"), tenantId,
                terminalId, tenantId == null ? null : 1L, tenantId == null ? null : UUID.randomUUID(), messageId);
    }

    private static AccountJournalSnapshotVO journal(String operationId, UUID journalId, String amount,
            String lineAmount) {
        return journal(operationId, journalId, amount, lineAmount, AccountOperationType.DEBIT, "TEST");
    }

    private static AccountJournalSnapshotVO journal(String operationId, UUID journalId,
            AccountOperationType operationType, String sourceType) {
        return journal(operationId, journalId, "2.00", "2.00", operationType, sourceType);
    }

    private static AccountJournalSnapshotVO journal(String operationId, UUID journalId, String amount,
            String lineAmount, AccountOperationType operationType, String sourceType) {
        return new AccountJournalSnapshotVO(operationId, ACCOUNT_ID, operationType,
                OperationStatus.POSTED, null, sourceType, operationId, journalId, new BigDecimal(amount), CurrencyCode.CNY,
                Instant.parse("2026-12-12T08:01:00Z"), List.of(
                        new AccountJournalLineVO((short) 1, "CUSTOMER_AVAILABLE", "test", CurrencyCode.CNY,
                                new BigDecimal(lineAmount), BigDecimal.ZERO),
                        new AccountJournalLineVO((short) 2, "MERCHANT_SETTLEMENT", "test", CurrencyCode.CNY,
                                BigDecimal.ZERO, new BigDecimal(lineAmount))));
    }
}
