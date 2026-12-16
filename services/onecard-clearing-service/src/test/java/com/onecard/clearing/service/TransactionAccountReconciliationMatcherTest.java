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

        assertThat(matcher.reconcile(List.of(transaction), List.of(journal)).differences()).isEmpty();

        var mismatch = transaction("operation-1", TransactionReconciliationType.DEBIT, "COMPLETED", JOURNAL_ID,
                "4.25", null, null, null);
        assertThat(matcher.reconcile(List.of(mismatch), List.of(journal)).differences())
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

        assertThat(matcher.reconcile(List.of(first, duplicate, pending), List.of()).differences())
                .extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactlyInAnyOrder("OFFLINE_ACCOUNT_JOURNAL_MISSING", "DUPLICATE_TERMINAL_SEQUENCE",
                        "DUPLICATE_DEVICE_MESSAGE", "OFFLINE_ACCOUNT_JOURNAL_MISSING", "TRANSACTION_STATE_NOT_FINAL");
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
        return new AccountJournalSnapshotVO(operationId, ACCOUNT_ID, AccountOperationType.DEBIT,
                OperationStatus.POSTED, null, "TEST", operationId, journalId, new BigDecimal(amount), CurrencyCode.CNY,
                Instant.parse("2026-12-12T08:01:00Z"), List.of(
                        new AccountJournalLineVO((short) 1, "CUSTOMER_AVAILABLE", "test", CurrencyCode.CNY,
                                new BigDecimal(lineAmount), BigDecimal.ZERO),
                        new AccountJournalLineVO((short) 2, "MERCHANT_SETTLEMENT", "test", CurrencyCode.CNY,
                                BigDecimal.ZERO, new BigDecimal(lineAmount))));
    }
}
