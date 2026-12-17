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

        assertThat(matcher.reconcile(List.of(transaction), List.of(journal), List.of()).differences()).isEmpty();

        var mismatch = transaction("operation-1", TransactionReconciliationType.DEBIT, "COMPLETED", JOURNAL_ID,
                "4.25", null, null, null);
        assertThat(matcher.reconcile(List.of(mismatch), List.of(journal), List.of()).differences())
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

        assertThat(matcher.reconcile(List.of(first, duplicate, pending), List.of(), List.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder("OFFLINE_ACCOUNT_JOURNAL_MISSING", "DUPLICATE_TERMINAL_SEQUENCE",
                        "DUPLICATE_DEVICE_MESSAGE", "OFFLINE_ACCOUNT_JOURNAL_MISSING", "TRANSACTION_STATE_NOT_FINAL");
    }

    @Test
    void classifiesUnmatchedOwnedJournalOperationsAndLinksKnownPaymentAndReservationEntries() {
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
                List.of(new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                                paymentCredit.operationId(), null, "PAYMENT", ACCOUNT_ID, paymentCredit.journalId(),
                                new BigDecimal("2.00"), "CNY", true, true),
                        new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                                paymentReversal.operationId(), null, "PAYMENT_REFUND", ACCOUNT_ID, null,
                                new BigDecimal("2.00"), "CNY", true, true))).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder("ACCOUNT_JOURNAL_WITHOUT_TRANSACTION",
                        "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION", "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION",
                        "ACCOUNT_JOURNAL_UNBALANCED", "PAYMENT_ACCOUNT_JOURNAL_WITHOUT_PAYMENT",
                        "PAYMENT_REVERSAL_JOURNAL_WITHOUT_REFUND", "PAYMENT_TRANSACTION_MISSING");
    }

    @Test
    void reportsMissingPostedRefundJournalAndAmountMismatch() {
        UUID missingAccountId = UUID.randomUUID();
        var missingRefund = new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                "missing-refund-operation", "parent-operation", "PAYMENT_REFUND", missingAccountId, null,
                new BigDecimal("1.00"), "CNY", true, true);
        assertThat(matcher.reconcile(List.of(), List.of(), List.of(missingRefund)).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("PAYMENT_REFUND_JOURNAL_MISSING");

        var paymentRefund = new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                "refund-operation", "original-payment-operation", "PAYMENT_REFUND", ACCOUNT_ID, null,
                new BigDecimal("3.00"), "CNY", true, true);
        var matchedReversal = journal("refund-operation", UUID.randomUUID(), "3.00", "3.00",
                AccountOperationType.CREDIT_REVERSAL, "PAYMENT_REFUND", "original-payment-operation");
        assertThat(matcher.reconcile(List.of(), List.of(matchedReversal), List.of(paymentRefund)).differences()).isEmpty();

        var accountReversal = journal("refund-operation", UUID.randomUUID(), "2.00", "2.00",
                AccountOperationType.CREDIT_REVERSAL, "PAYMENT_REFUND", "original-payment-operation");
        assertThat(matcher.reconcile(List.of(), List.of(accountReversal), List.of(paymentRefund)).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("PAYMENT_ACCOUNT_AMOUNT_MISMATCH");

        var wrongOriginalOperation = journal("refund-operation", UUID.randomUUID(), "3.00", "3.00",
                AccountOperationType.CREDIT_REVERSAL, "PAYMENT_REFUND", "other-payment-operation");
        assertThat(matcher.reconcile(List.of(), List.of(wrongOriginalOperation), List.of(paymentRefund)).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("PAYMENT_REFUND_ORIGINAL_OPERATION_MISMATCH");
    }

    @Test
    void comparesPaymentSnapshotWithTransactionCreditBeforeCheckingItsAccountJournal() {
        UUID transactionJournalId = UUID.randomUUID();
        var transaction = transaction("payment-credit", TransactionReconciliationType.CREDIT, "COMPLETED",
                transactionJournalId, "2.00", null, null, null);
        var accountJournal = journal("payment-credit", transactionJournalId, "2.00", "2.00",
                AccountOperationType.CREDIT, "PAYMENT_CHANNEL");
        var payment = new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                "payment-credit", null, "PAYMENT", ACCOUNT_ID, UUID.randomUUID(), new BigDecimal("3.00"), "CNY",
                true, true);

        assertThat(matcher.reconcile(List.of(transaction), List.of(accountJournal), List.of(payment)).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder("PAYMENT_TRANSACTION_JOURNAL_ID_MISMATCH",
                        "PAYMENT_TRANSACTION_AMOUNT_MISMATCH");
    }

    @Test
    void reportsPostedPaymentWithoutAccountJournalEvenWhenTransactionIsNotFinal() {
        var transaction = transaction("payment-credit", TransactionReconciliationType.CREDIT, "CREDIT_UNKNOWN",
                null, "2.00", null, null, null);
        var payment = new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                "payment-credit", null, "PAYMENT", ACCOUNT_ID, UUID.randomUUID(), new BigDecimal("2.00"),
                "CNY", true, true);

        assertThat(matcher.reconcile(List.of(transaction), List.of(), List.of(payment)).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder("TRANSACTION_STATE_NOT_FINAL", "PAYMENT_ACCOUNT_JOURNAL_MISSING");
    }

    @Test
    void leavesUnknownOnlineDebitPendingAndDoesNotRequireAJournalForRejection() {
        var unknown = transaction("online-timeout", TransactionReconciliationType.DEBIT, "DEBIT_UNKNOWN", null,
                "2.00", null, null, null);
        var rejected = transaction("online-rejected", TransactionReconciliationType.DEBIT, "REJECTED", null,
                "2.00", null, null, null);

        assertThat(matcher.reconcile(List.of(unknown, rejected), List.of(), List.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("TRANSACTION_STATE_NOT_FINAL");
    }

    @Test
    void distinguishesAnUnresolvedOnlineOperationFromItsOfflineReconciliationRecord() {
        var onlineUnknown = transaction("online-to-offline", TransactionReconciliationType.DEBIT,
                "DEBIT_UNKNOWN", null, "2.00", null, null, null);
        var offlinePending = transaction("online-to-offline", TransactionReconciliationType.OFFLINE_CONSUMPTION,
                "ONLINE_PENDING", null, "2.00", "tenant-a", "terminal-a", UUID.randomUUID());

        assertThat(matcher.reconcile(List.of(onlineUnknown, offlinePending), List.of(), List.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::recordType,
                        TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("DEBIT", "TRANSACTION_STATE_NOT_FINAL"),
                        org.assertj.core.groups.Tuple.tuple("OFFLINE_CONSUMPTION", "TRANSACTION_STATE_NOT_FINAL"));

        UUID journalId = UUID.randomUUID();
        var onlineCompleted = transaction("online-to-offline", TransactionReconciliationType.DEBIT,
                "COMPLETED", journalId, "2.00", null, null, null);
        var offlineReconciled = transaction("online-to-offline", TransactionReconciliationType.OFFLINE_CONSUMPTION,
                "RECONCILED", journalId, "2.00", "tenant-a", "terminal-a", UUID.randomUUID());
        var journal = journal("online-to-offline", journalId, AccountOperationType.DEBIT, "DEVICE_CONSUMPTION");

        assertThat(matcher.reconcile(List.of(onlineCompleted, offlineReconciled), List.of(journal), List.of())
                .differences()).isEmpty();
    }

    @Test
    void doesNotClassifyPaymentOperationsOutsideTheSealedRangeAsMissing() {
        var payment = new TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence(
                "payment-outside-range", null, "PAYMENT", ACCOUNT_ID, UUID.randomUUID(),
                new BigDecimal("2.00"), "CNY", false, true);
        var accountJournal = journal("payment-outside-range", UUID.randomUUID(),
                AccountOperationType.CREDIT, "PAYMENT_CHANNEL");

        assertThat(matcher.reconcile(List.of(), List.of(accountJournal), List.of(payment)).differences()).isEmpty();
    }

    @Test
    void matchesOfflineReviewSettlementByJournalIdWithoutReportingItAsAnOrphan() {
        UUID settlementJournalId = UUID.randomUUID();
        var offline = transaction("offline-operation", TransactionReconciliationType.OFFLINE_CONSUMPTION,
                "POSTED", settlementJournalId, "2.00", "tenant-a", "terminal-a", UUID.randomUUID());
        var settlement = journal("review-settlement", settlementJournalId, AccountOperationType.RESERVATION_SETTLEMENT,
                "DEVICE_CONSUMPTION");

        assertThat(matcher.reconcile(List.of(offline), List.of(settlement), List.of()).differences()).isEmpty();
    }

    @Test
    void linksOfflineReservationReleaseAndClassifiesAnOrphanedRelease() {
        var rejectedOffline = transaction("offline-rejected", TransactionReconciliationType.OFFLINE_CONSUMPTION,
                "REJECTED_RECONCILED", null, "2.00", "tenant-a", "terminal-a", UUID.randomUUID());
        String releaseOperationId = rejectedOffline.reservationReleaseOperationId();
        var release = journal(releaseOperationId, UUID.randomUUID(), AccountOperationType.RESERVATION_RELEASE,
                "RESERVATION");

        assertThat(matcher.reconcile(List.of(rejectedOffline), List.of(release), List.of()).differences()).isEmpty();

        var wrongRelease = journal(releaseOperationId, UUID.randomUUID(), "1.00", "1.00",
                AccountOperationType.RESERVATION_RELEASE, "RESERVATION");
        assertThat(matcher.reconcile(List.of(rejectedOffline), List.of(wrongRelease), List.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("OFFLINE_RESERVATION_RELEASE_AMOUNT_MISMATCH");

        assertThat(matcher.reconcile(List.of(), List.of(release), List.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("OFFLINE_RESERVATION_RELEASE_WITHOUT_TRANSACTION");
    }

    @Test
    void matchesOfflineSettlementAndReleaseAcrossRecordedDatesByStableIdentity() {
        UUID settlementJournalId = UUID.randomUUID();
        var postedOffline = transaction("offline-settled", TransactionReconciliationType.OFFLINE_CONSUMPTION,
                "POSTED", settlementJournalId, "2.00", "tenant-a", "terminal-a", UUID.randomUUID());
        AccountJournalSnapshotVO settlement = withCreatedAt(journal("settlement-review", settlementJournalId,
                AccountOperationType.RESERVATION_SETTLEMENT, "DEVICE_CONSUMPTION"),
                Instant.parse("2026-12-13T08:00:00Z"));

        var rejectedOffline = transaction("offline-rejected-later", TransactionReconciliationType.OFFLINE_CONSUMPTION,
                "REJECTED_RECONCILED", null, "2.00", "tenant-a", "terminal-b", UUID.randomUUID());
        AccountJournalSnapshotVO release = withCreatedAt(journal(rejectedOffline.reservationReleaseOperationId(),
                UUID.randomUUID(), AccountOperationType.RESERVATION_RELEASE, "RESERVATION"),
                Instant.parse("2026-12-14T08:00:00Z"));

        assertThat(matcher.reconcile(List.of(postedOffline, rejectedOffline), List.of(settlement, release), List.of())
                .differences()).isEmpty();
    }

    private static AccountJournalSnapshotVO withCreatedAt(AccountJournalSnapshotVO journal, Instant createdAt) {
        return new AccountJournalSnapshotVO(journal.operationId(), journal.accountId(), journal.operationType(),
                journal.status(), journal.originalOperationId(), journal.sourceType(), journal.sourceRef(),
                journal.journalId(), journal.amount(), journal.currency(), createdAt, journal.lines());
    }

    private static TransactionReconciliationSnapshotVO transaction(String operationId,
            TransactionReconciliationType type, String state, UUID journalId, String amount,
            String tenantId, String terminalId, UUID messageId) {
        return new TransactionReconciliationSnapshotVO(type, operationId, ACCOUNT_ID, UUID.randomUUID(),
                new BigDecimal(amount), TransactionCurrencyCode.CNY, "TEST", operationId, state, journalId,
                Instant.parse("2026-12-12T08:00:00Z"), Instant.parse("2026-12-12T08:01:00Z"), tenantId,
                terminalId, tenantId == null ? null : 1L, tenantId == null ? null : UUID.randomUUID(), messageId,
                type == TransactionReconciliationType.OFFLINE_CONSUMPTION
                        ? reservationReleaseOperationId(operationId) : null);
    }

    private static String reservationReleaseOperationId(String operationId) {
        return "offline-reconcile:" + UUID.nameUUIDFromBytes(
                operationId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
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
        return journal(operationId, journalId, amount, lineAmount, operationType, sourceType, null);
    }

    private static AccountJournalSnapshotVO journal(String operationId, UUID journalId, String amount,
            String lineAmount, AccountOperationType operationType, String sourceType, String originalOperationId) {
        return new AccountJournalSnapshotVO(operationId, ACCOUNT_ID, operationType,
                OperationStatus.POSTED, originalOperationId, sourceType, operationId, journalId,
                new BigDecimal(amount), CurrencyCode.CNY,
                Instant.parse("2026-12-12T08:01:00Z"), List.of(
                        new AccountJournalLineVO((short) 1, "CUSTOMER_AVAILABLE", "test", CurrencyCode.CNY,
                                new BigDecimal(lineAmount), BigDecimal.ZERO),
                        new AccountJournalLineVO((short) 2, "MERCHANT_SETTLEMENT", "test", CurrencyCode.CNY,
                                BigDecimal.ZERO, new BigDecimal(lineAmount))));
    }
}
