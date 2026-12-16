package com.onecard.clearing.service;

import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.account.api.dto.AccountJournalSnapshotVO;
import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ReconciliationSourceSnapshotReader {
    private final ReconciliationSourceSnapshotService sources;

    public ReconciliationSourceSnapshotReader(ReconciliationSourceSnapshotService sources) {
        this.sources = sources;
    }

    public SourceRead<AccountJournalSnapshotVO> accountJournals(Instant from, Instant to) {
        List<AccountJournalSnapshotVO> items = new ArrayList<>();
        Instant snapshotAt = null;
        Instant completeThrough = null;
        Instant afterCreatedAt = null;
        UUID afterJournalId = null;
        while (true) {
            AccountJournalSnapshotPageVO page = sources.accountJournals(new AccountJournalSnapshotQuery(
                    from, to, afterCreatedAt, afterJournalId, 500, snapshotAt));
            validatePage(page.snapshotAt(), page.completeThrough(), page.complete(), snapshotAt, completeThrough,
                    to, "ACCOUNT_RECONCILIATION_INCONSISTENT", "ACCOUNT_RECONCILIATION_INCOMPLETE");
            snapshotAt = page.snapshotAt();
            completeThrough = page.completeThrough();
            items.addAll(page.items());
            if (!page.hasMore()) {
                if (page.nextCreatedAt() != null || page.nextJournalId() != null) {
                    throw new BizException("ACCOUNT_RECONCILIATION_CURSOR_INVALID",
                            "Account snapshot returned a cursor without more pages");
                }
                return new SourceRead<>(List.copyOf(items), snapshotAt, completeThrough, page.complete());
            }
            if (page.items().isEmpty() || page.nextCreatedAt() == null || page.nextJournalId() == null
                    || (afterCreatedAt != null && (page.nextCreatedAt().isBefore(afterCreatedAt)
                            || page.nextCreatedAt().equals(afterCreatedAt)
                                    && page.nextJournalId().toString().compareTo(afterJournalId.toString()) <= 0))) {
                throw new BizException("ACCOUNT_RECONCILIATION_CURSOR_INVALID",
                        "Account snapshot returned an invalid cursor");
            }
            afterCreatedAt = page.nextCreatedAt();
            afterJournalId = page.nextJournalId();
        }
    }

    public SourceRead<TransactionReconciliationSnapshotVO> transactions(Instant from, Instant to) {
        List<TransactionReconciliationSnapshotVO> items = new ArrayList<>();
        Instant snapshotAt = null;
        Instant completeThrough = null;
        Instant afterCreatedAt = null;
        String afterOperationId = null;
        com.onecard.transaction.api.dto.TransactionReconciliationType afterRecordType = null;
        while (true) {
            TransactionReconciliationSnapshotPageVO page = sources.transactions(
                    new TransactionReconciliationQuery(from, to, afterCreatedAt, afterOperationId,
                            afterRecordType, 500, snapshotAt));
            validatePage(page.snapshotAt(), page.completeThrough(), page.complete(), snapshotAt, completeThrough,
                    to, "TRANSACTION_RECONCILIATION_INCONSISTENT", "TRANSACTION_RECONCILIATION_INCOMPLETE");
            snapshotAt = page.snapshotAt();
            completeThrough = page.completeThrough();
            items.addAll(page.items());
            if (!page.hasMore()) {
                if (page.nextCreatedAt() != null || page.nextOperationId() != null || page.nextRecordType() != null) {
                    throw new BizException("TRANSACTION_RECONCILIATION_CURSOR_INVALID",
                            "Transaction snapshot returned a cursor without more pages");
                }
                return new SourceRead<>(List.copyOf(items), snapshotAt, completeThrough, page.complete());
            }
            if (page.items().isEmpty() || page.nextCreatedAt() == null || page.nextOperationId() == null
                    || page.nextRecordType() == null || (afterCreatedAt != null
                    && compareCursor(page.nextCreatedAt(), page.nextOperationId(), page.nextRecordType(),
                            afterCreatedAt, afterOperationId, afterRecordType) <= 0)) {
                throw new BizException("TRANSACTION_RECONCILIATION_CURSOR_INVALID",
                        "Transaction snapshot returned an invalid cursor");
            }
            afterCreatedAt = page.nextCreatedAt();
            afterOperationId = page.nextOperationId();
            afterRecordType = page.nextRecordType();
        }
    }

    private static int compareCursor(Instant createdAt, String operationId,
            com.onecard.transaction.api.dto.TransactionReconciliationType recordType,
            Instant otherCreatedAt, String otherOperationId,
            com.onecard.transaction.api.dto.TransactionReconciliationType otherRecordType) {
        int created = createdAt.compareTo(otherCreatedAt);
        if (created != 0) return created;
        int operation = operationId.compareTo(otherOperationId);
        if (operation != 0) return operation;
        return recordType.name().compareTo(otherRecordType.name());
    }

    private static void validatePage(Instant snapshotAt, Instant completeThrough, boolean complete,
            Instant expectedSnapshotAt, Instant expectedCompleteThrough, Instant requestedTo, String inconsistentCode,
            String incompleteCode) {
        if (snapshotAt == null || completeThrough == null || (expectedSnapshotAt != null
                && (!snapshotAt.equals(expectedSnapshotAt) || !completeThrough.equals(expectedCompleteThrough)))) {
            throw new BizException(inconsistentCode, "Reconciliation source watermark changed during pagination");
        }
        if (!complete || completeThrough.isBefore(requestedTo)) {
            throw new BizException(incompleteCode, "Reconciliation source snapshot is incomplete");
        }
    }

    public record SourceRead<T>(List<T> items, Instant snapshotAt, Instant completeThrough, boolean complete) {
        public SourceRead {
            items = List.copyOf(items);
        }
    }
}
