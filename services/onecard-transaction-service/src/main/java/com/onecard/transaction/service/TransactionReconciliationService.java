package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import com.onecard.transaction.mapper.TransactionReconciliationMapper;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionReconciliationService {
    private static final Duration MAX_RANGE = Duration.ofDays(31);
    private static final int MAX_LIMIT = 500;

    private final TransactionReconciliationMapper mapper;

    public TransactionReconciliationService(TransactionReconciliationMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TransactionReconciliationSnapshotPageVO findSnapshots(TransactionReconciliationQuery query) {
        if (query.from() == null || query.to() == null || !query.from().isBefore(query.to())
                || Duration.between(query.from(), query.to()).compareTo(MAX_RANGE) > 0) {
            throw new BizException("TRANSACTION_RECONCILIATION_RANGE_INVALID",
                    "Transaction reconciliation range must be positive and at most 31 days");
        }
        boolean noCursor = query.afterCreatedAt() == null && query.afterOperationId() == null
                && query.afterRecordType() == null;
        boolean completeCursor = query.afterCreatedAt() != null && query.afterOperationId() != null
                && !query.afterOperationId().isBlank() && query.afterRecordType() != null;
        if (!noCursor && !completeCursor) {
            throw new BizException("TRANSACTION_RECONCILIATION_CURSOR_INVALID",
                    "Transaction reconciliation cursor is incomplete");
        }
        if (completeCursor && (query.afterCreatedAt().isBefore(query.from())
                || !query.afterCreatedAt().isBefore(query.to()))) {
            throw new BizException("TRANSACTION_RECONCILIATION_CURSOR_INVALID",
                    "Transaction reconciliation cursor is outside the requested range");
        }
        if (query.limit() < 1 || query.limit() > MAX_LIMIT) {
            throw new BizException("TRANSACTION_RECONCILIATION_LIMIT_INVALID",
                    "Transaction reconciliation page size must be between 1 and 500");
        }

        List<TransactionReconciliationSnapshotVO> snapshots = mapper.findSnapshots(query, query.limit() + 1);
        boolean hasMore = snapshots.size() > query.limit();
        List<TransactionReconciliationSnapshotVO> items = hasMore
                ? snapshots.subList(0, query.limit()) : snapshots;
        if (!hasMore) return new TransactionReconciliationSnapshotPageVO(items, null, null, null, false);

        TransactionReconciliationSnapshotVO last = items.getLast();
        return new TransactionReconciliationSnapshotPageVO(items, last.createdAt(), last.operationId(),
                last.recordType(), true);
    }
}
