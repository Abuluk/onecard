package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.entity.VoucherClaimRecord;
import com.onecard.transaction.mapper.VoucherLifecycleMapper;
import com.onecard.transaction.vo.VoucherRedemptionPageVO;
import com.onecard.transaction.vo.VoucherRedemptionVO;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VoucherRedemptionService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final VoucherLifecycleMapper vouchers;
    private final Clock clock;

    @Autowired
    public VoucherRedemptionService(VoucherLifecycleMapper vouchers) {
        this(vouchers, Clock.systemUTC());
    }

    VoucherRedemptionService(VoucherLifecycleMapper vouchers, Clock clock) {
        this.vouchers = vouchers;
        this.clock = clock;
    }

    @Transactional
    public VoucherRedemptionVO reserve(String operationId, UUID claimId, UUID accountId, String tenantId,
            String terminalId, java.time.Instant occurredAt, BigDecimal purchaseAmount) {
        VoucherRedemptionVO existing = vouchers.redemptionByOperation(operationId);
        if (existing != null) return matching(existing, claimId, accountId, tenantId, terminalId, purchaseAmount);
        if (purchaseAmount == null || purchaseAmount.signum() <= 0) {
            throw new BizException("VALIDATION_ERROR", "Voucher purchase amount must be positive");
        }
        BigDecimal purchase = currencyAmount(purchaseAmount);
        VoucherClaimRecord claim = vouchers.claimByIdForUpdate(claimId);
        if (claim == null || !claim.accountId().equals(accountId)) {
            throw new BizException("VOUCHER_CLAIM_NOT_FOUND", "Voucher claim does not belong to the transaction account");
        }
        VoucherRedemptionVO repeated = vouchers.redemptionByOperation(operationId);
        if (repeated != null) return matching(repeated, claimId, accountId, tenantId, terminalId, purchase);
        if (!"ACTIVE".equals(claim.claimStatus()) || !"ACTIVE".equals(claim.campaignStatus())) {
            throw new BizException("VOUCHER_CLAIM_UNAVAILABLE", "Voucher claim is not available for redemption");
        }
        if (claim.expiresOn().isBefore(LocalDate.now(clock.withZone(BUSINESS_ZONE)))) {
            throw new BizException("VOUCHER_EXPIRED", "Voucher claim has expired");
        }

        RedemptionAmounts amounts = calculate(claim, purchase);
        BigDecimal remainingAmount = "满减券".equals(claim.type())
                ? BigDecimal.ZERO : claim.remainingAmount().subtract(amounts.voucherAmount());
        int remainingUses = claim.remainingUses();
        if ("满减券".equals(claim.type()) || "次卡券".equals(claim.type())) remainingUses--;
        vouchers.updateClaimUsage(claimId, remainingAmount.max(BigDecimal.ZERO), remainingUses);
        vouchers.insertRedemption(UUID.randomUUID(), operationId, claim, tenantId, terminalId, occurredAt, purchase,
                amounts.voucherAmount(), amounts.accountAmount());
        if (amounts.accountAmount().signum() == 0) vouchers.completeRedemption(operationId);
        return vouchers.redemptionByOperation(operationId);
    }

    @Transactional
    public void complete(String operationId) {
        vouchers.completeRedemption(operationId);
    }

    @Transactional
    public void release(String operationId) {
        VoucherRedemptionVO redemption = vouchers.redemptionByOperation(operationId);
        if (redemption == null || "RELEASED".equals(redemption.status()) || "REDEEMED".equals(redemption.status())) return;
        VoucherClaimRecord claim = vouchers.claimByIdForUpdate(redemption.claimId());
        VoucherRedemptionVO current = vouchers.redemptionByOperationForUpdate(operationId);
        if (claim == null || current == null || !"PROCESSING".equals(current.status())) return;

        BigDecimal restoredAmount = BigDecimal.ZERO;
        int restoredUses = 0;
        if ("满减券".equals(claim.type())) {
            restoredAmount = claim.value();
            restoredUses = 1;
        } else if ("储值券".equals(claim.type())) {
            restoredAmount = new BigDecimal(current.voucherAmount());
        } else if ("次卡券".equals(claim.type())) {
            restoredUses = 1;
        }
        vouchers.updateClaimUsage(claim.claimId(), claim.remainingAmount().add(restoredAmount),
                claim.remainingUses() + restoredUses);
        vouchers.markRedemptionReleased(operationId);
    }

    @Transactional(readOnly = true)
    public VoucherRedemptionVO find(String operationId) {
        return vouchers.redemptionByOperation(operationId);
    }

    @Transactional(readOnly = true)
    public VoucherRedemptionPageVO page(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BizException("VALIDATION_ERROR", "Voucher redemption page is invalid");
        }
        return vouchers.redemptions(page, size);
    }

    private static RedemptionAmounts calculate(VoucherClaimRecord claim, BigDecimal purchase) {
        BigDecimal applied;
        if ("满减券".equals(claim.type())) {
            if (claim.remainingUses() < 1 || purchase.compareTo(claim.threshold()) < 0) {
                throw new BizException("VOUCHER_THRESHOLD_NOT_MET", "Purchase amount does not meet the voucher threshold");
            }
            applied = claim.value().min(purchase.subtract(claim.threshold()));
        } else if ("储值券".equals(claim.type())) {
            applied = claim.remainingAmount().min(purchase);
        } else if ("次卡券".equals(claim.type())) {
            if (claim.remainingUses() < 1) throw new BizException("VOUCHER_EXHAUSTED", "Count voucher has no uses remaining");
            applied = purchase;
        } else {
            throw new BizException("VOUCHER_TYPE_INVALID", "Voucher type cannot be redeemed");
        }
        if (applied.signum() <= 0) throw new BizException("VOUCHER_NOT_APPLICABLE", "Voucher does not apply to this purchase");
        BigDecimal accountAmount = purchase.subtract(applied);
        return new RedemptionAmounts(currencyAmount(applied), currencyAmount(accountAmount));
    }

    private static VoucherRedemptionVO matching(VoucherRedemptionVO existing, UUID claimId, UUID accountId,
            String tenantId, String terminalId, BigDecimal purchaseAmount) {
        if (!existing.claimId().equals(claimId) || !existing.accountId().equals(accountId)
                || !existing.tenantId().equals(tenantId) || !existing.terminalId().equals(terminalId)
                || new BigDecimal(existing.purchaseAmount()).compareTo(purchaseAmount) != 0) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Device operation ID was already used for another voucher purchase");
        }
        return existing;
    }

    private static BigDecimal currencyAmount(BigDecimal amount) {
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException invalidAmount) {
            throw new BizException("VALIDATION_ERROR", "Voucher amount must use at most two decimal places");
        }
    }

    private record RedemptionAmounts(BigDecimal voucherAmount, BigDecimal accountAmount) {
    }
}
