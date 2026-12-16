package com.onecard.account.service;

import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.account.api.dto.AccountJournalSnapshotVO;
import com.onecard.account.mapper.AccountReconciliationMapper;
import com.onecard.common.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class AccountLedgerReconciliationService {

    private final AccountReconciliationMapper mapper;

    public AccountLedgerReconciliationService(AccountReconciliationMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReconciliationResult reconcile() {
        return new ReconciliationResult(mapper.accountCount(), mapper.accountMismatches().stream()
                .map(item -> new AccountMismatch(item.accountId(), item.bookBalance(), item.availableBalance(),
                        item.reservedBalance(), item.ledgerAvailableBalance(), item.ledgerReservedBalance())).toList(),
                mapper.unbalancedJournalIds());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AccountJournalSnapshotPageVO findJournalSnapshots(AccountJournalSnapshotQuery query) {
        if (query.from() == null || query.to() == null || !query.from().isBefore(query.to())
                || Duration.between(query.from(), query.to()).compareTo(Duration.ofDays(31)) > 0) {
            throw new BizException("ACCOUNT_JOURNAL_RANGE_INVALID",
                    "Journal snapshot range must be positive and at most 31 days");
        }
        if ((query.afterCreatedAt() == null) != (query.afterJournalId() == null)
                || (query.afterCreatedAt() != null
                        && (query.afterCreatedAt().isBefore(query.from())
                                || !query.afterCreatedAt().isBefore(query.to())))) {
            throw new BizException("ACCOUNT_JOURNAL_CURSOR_INVALID", "Journal snapshot cursor is invalid");
        }
        if (query.afterCreatedAt() != null && query.snapshotAt() == null) {
            throw new BizException("ACCOUNT_JOURNAL_CURSOR_INVALID", "Snapshot cursor must include snapshotAt");
        }
        if (query.snapshotAt() != null && query.afterCreatedAt() != null
                && query.afterCreatedAt().isAfter(query.snapshotAt())) {
            throw new BizException("ACCOUNT_JOURNAL_CURSOR_INVALID", "Journal cursor is after the snapshot watermark");
        }
        if (query.snapshotAt() != null && (query.snapshotAt().isBefore(query.from())
                || query.snapshotAt().isAfter(Instant.now().plusSeconds(5)))) {
            throw new BizException("ACCOUNT_JOURNAL_SNAPSHOT_INVALID", "Journal snapshot time is invalid");
        }
        if (query.limit() < 1 || query.limit() > 500) {
            throw new BizException("ACCOUNT_JOURNAL_LIMIT_INVALID", "Journal snapshot limit must be between 1 and 500");
        }

        var read = mapper.journalSnapshots(query, query.limit() + 1);
        var snapshots = read.snapshots();
        boolean hasMore = snapshots.size() > query.limit();
        var items = hasMore ? snapshots.subList(0, query.limit()) : snapshots;
        Instant completeThrough = query.to().isBefore(read.snapshotAt()) ? query.to() : read.snapshotAt();
        boolean complete = !completeThrough.isBefore(query.to());
        if (!hasMore) return new AccountJournalSnapshotPageVO(items, null, null, false,
                read.snapshotAt(), completeThrough, complete);

        AccountJournalSnapshotVO last = items.getLast();
        return new AccountJournalSnapshotPageVO(items, last.createdAt(), last.journalId(), true,
                read.snapshotAt(), completeThrough, complete);
    }

    public record ReconciliationResult(int accountCount, List<AccountMismatch> accountMismatches,
            List<UUID> unbalancedJournalIds) {
        public ReconciliationResult {
            accountMismatches = List.copyOf(accountMismatches);
            unbalancedJournalIds = List.copyOf(unbalancedJournalIds);
        }
    }

    public record AccountMismatch(UUID accountId, BigDecimal bookBalance, BigDecimal availableBalance,
            BigDecimal reservedBalance, BigDecimal ledgerAvailableBalance, BigDecimal ledgerReservedBalance) {
    }
}
