package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotPageVO;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotQuery;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotVO;
import com.onecard.transaction.mapper.VoucherLifecycleMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VoucherRedemptionSnapshotService {
    private static final Duration MAX_RANGE = Duration.ofDays(31);
    private static final int MAX_LIMIT = 500;
    private final VoucherLifecycleMapper vouchers;

    public VoucherRedemptionSnapshotService(VoucherLifecycleMapper vouchers) {
        this.vouchers = vouchers;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VoucherRedemptionSnapshotPageVO page(VoucherRedemptionSnapshotQuery query) {
        if (query.from() == null || query.to() == null || !query.from().isBefore(query.to())
                || Duration.between(query.from(), query.to()).compareTo(MAX_RANGE) > 0) {
            throw new BizException("VOUCHER_REDEMPTION_RANGE_INVALID",
                    "Voucher redemption snapshot range must be positive and at most 31 days");
        }
        boolean noCursor = query.afterRedeemedAt() == null && query.afterRedemptionId() == null;
        boolean completeCursor = query.afterRedeemedAt() != null && query.afterRedemptionId() != null;
        if (!noCursor && !completeCursor) {
            throw new BizException("VOUCHER_REDEMPTION_CURSOR_INVALID", "Voucher redemption cursor is incomplete");
        }
        Instant snapshotAt = query.snapshotAt() == null ? Instant.now() : query.snapshotAt();
        if (snapshotAt.isBefore(query.from()) || snapshotAt.isAfter(Instant.now().plusSeconds(5))) {
            throw new BizException("VOUCHER_REDEMPTION_SNAPSHOT_INVALID", "Voucher redemption snapshot time is invalid");
        }
        if (completeCursor && (query.afterRedeemedAt().isBefore(query.from())
                || !query.afterRedeemedAt().isBefore(snapshotAt))) {
            throw new BizException("VOUCHER_REDEMPTION_CURSOR_INVALID", "Voucher redemption cursor is outside the snapshot");
        }
        if (query.limit() < 1 || query.limit() > MAX_LIMIT) {
            throw new BizException("VOUCHER_REDEMPTION_LIMIT_INVALID", "Voucher redemption page size must be between 1 and 500");
        }

        List<VoucherRedemptionSnapshotVO> rows = vouchers.redemptionSnapshots(query, query.limit() + 1, snapshotAt);
        boolean hasMore = rows.size() > query.limit();
        List<VoucherRedemptionSnapshotVO> items = hasMore ? rows.subList(0, query.limit()) : rows;
        Instant completeThrough = query.to().isBefore(snapshotAt) ? query.to() : snapshotAt;
        boolean complete = !completeThrough.isBefore(query.to());
        if (!hasMore) {
            return new VoucherRedemptionSnapshotPageVO(items, snapshotAt, completeThrough, complete, null, null, false);
        }
        VoucherRedemptionSnapshotVO last = items.getLast();
        return new VoucherRedemptionSnapshotPageVO(items, snapshotAt, completeThrough, complete,
                last.redeemedAt(), last.redemptionId(), true);
    }
}
