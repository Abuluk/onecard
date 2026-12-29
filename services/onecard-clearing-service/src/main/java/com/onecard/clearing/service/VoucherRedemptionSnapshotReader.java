package com.onecard.clearing.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotPageVO;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotQuery;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotVO;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class VoucherRedemptionSnapshotReader {
    private final ReconciliationSourceSnapshotService sources;

    public VoucherRedemptionSnapshotReader(ReconciliationSourceSnapshotService sources) {
        this.sources = sources;
    }

    public SourceRead read(Instant from, Instant to) {
        List<VoucherRedemptionSnapshotVO> items = new ArrayList<>();
        Instant snapshotAt = null;
        Instant completeThrough = null;
        Instant afterRedeemedAt = null;
        UUID afterRedemptionId = null;
        while (true) {
            VoucherRedemptionSnapshotPageVO page = sources.voucherRedemptions(new VoucherRedemptionSnapshotQuery(
                    from, to, afterRedeemedAt, afterRedemptionId, 500, snapshotAt));
            if (page.snapshotAt() == null || page.completeThrough() == null
                    || (snapshotAt != null && (!snapshotAt.equals(page.snapshotAt())
                            || !completeThrough.equals(page.completeThrough())))) {
                throw new BizException("VOUCHER_SETTLEMENT_SNAPSHOT_INCONSISTENT",
                        "Voucher redemption snapshot watermark changed during pagination");
            }
            if (!page.complete() || page.completeThrough().isBefore(to)) {
                throw new BizException("VOUCHER_SETTLEMENT_SOURCE_INCOMPLETE",
                        "Voucher redemption snapshot is incomplete for the requested business day");
            }
            snapshotAt = page.snapshotAt();
            completeThrough = page.completeThrough();
            items.addAll(page.items());
            if (!page.hasMore()) {
                if (page.nextRedeemedAt() != null || page.nextRedemptionId() != null) {
                    throw new BizException("VOUCHER_SETTLEMENT_CURSOR_INVALID",
                            "Voucher redemption snapshot returned a cursor without more pages");
                }
                return new SourceRead(List.copyOf(items), snapshotAt, completeThrough);
            }
            if (page.items().isEmpty() || page.nextRedeemedAt() == null || page.nextRedemptionId() == null
                    || (afterRedeemedAt != null && compare(page.nextRedeemedAt(), page.nextRedemptionId(),
                            afterRedeemedAt, afterRedemptionId) <= 0)) {
                throw new BizException("VOUCHER_SETTLEMENT_CURSOR_INVALID",
                        "Voucher redemption snapshot returned an invalid cursor");
            }
            afterRedeemedAt = page.nextRedeemedAt();
            afterRedemptionId = page.nextRedemptionId();
        }
    }

    private static int compare(Instant redeemedAt, UUID redemptionId, Instant otherRedeemedAt,
            UUID otherRedemptionId) {
        int timestamp = redeemedAt.compareTo(otherRedeemedAt);
        return timestamp != 0 ? timestamp : redemptionId.toString().compareTo(otherRedemptionId.toString());
    }

    public record SourceRead(List<VoucherRedemptionSnapshotVO> items, Instant snapshotAt, Instant completeThrough) {
        public SourceRead {
            items = List.copyOf(items);
        }
    }
}
