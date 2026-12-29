package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.entity.VoucherClaimRecord;
import com.onecard.transaction.mapper.VoucherLifecycleMapper;
import com.onecard.transaction.vo.VoucherRedemptionVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VoucherRedemptionServiceTest {
    @Mock private VoucherLifecycleMapper vouchers;

    @Test
    void discountUsesLesserOfVoucherValueAndPurchaseAboveThreshold() {
        VoucherClaimRecord claim = claim("满减券", "25.00", "100.00", "0.00", 1);
        when(vouchers.claimByIdForUpdate(claim.claimId())).thenReturn(claim);

        new VoucherRedemptionService(vouchers).reserve("discount-1", claim.claimId(), claim.accountId(),
                "campus", "pos-1", Instant.now(), new BigDecimal("120.00"));

        verify(vouchers).updateClaimUsage(claim.claimId(), BigDecimal.ZERO, 0);
        verify(vouchers).insertRedemption(any(), org.mockito.ArgumentMatchers.eq("discount-1"),
                org.mockito.ArgumentMatchers.eq(claim), org.mockito.ArgumentMatchers.eq("campus"),
                org.mockito.ArgumentMatchers.eq("pos-1"), any(),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("120.00")),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("20.00")),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("100.00")));
    }

    @Test
    void storedValueUsesOnlyItsRemainingAmount() {
        VoucherClaimRecord claim = claim("储值券", "50.00", "0.00", "15.00", 0);
        when(vouchers.claimByIdForUpdate(claim.claimId())).thenReturn(claim);

        new VoucherRedemptionService(vouchers).reserve("stored-1", claim.claimId(), claim.accountId(),
                "campus", "pos-1", Instant.now(), new BigDecimal("20.00"));

        verify(vouchers).updateClaimUsage(claim.claimId(), new BigDecimal("0.00"), 0);
        verify(vouchers).insertRedemption(any(), org.mockito.ArgumentMatchers.eq("stored-1"),
                org.mockito.ArgumentMatchers.eq(claim), org.mockito.ArgumentMatchers.eq("campus"),
                org.mockito.ArgumentMatchers.eq("pos-1"), any(),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("20.00")),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("15.00")),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("5.00")));
    }

    @Test
    void countVoucherOffsetsFullPurchaseAndConsumesOneUse() {
        VoucherClaimRecord claim = claim("次卡券", "3.00", "0.00", "0.00", 3);
        when(vouchers.claimByIdForUpdate(claim.claimId())).thenReturn(claim);

        new VoucherRedemptionService(vouchers).reserve("count-1", claim.claimId(), claim.accountId(),
                "campus", "bus-1", Instant.now(), new BigDecimal("12.50"));

        verify(vouchers).updateClaimUsage(claim.claimId(), BigDecimal.ZERO, 2);
        verify(vouchers).insertRedemption(any(), org.mockito.ArgumentMatchers.eq("count-1"),
                org.mockito.ArgumentMatchers.eq(claim), org.mockito.ArgumentMatchers.eq("campus"),
                org.mockito.ArgumentMatchers.eq("bus-1"), any(),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("12.50")),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("12.50")),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("0.00")));
        verify(vouchers).completeRedemption("count-1");
    }

    @Test
    void discountRejectsPurchaseBelowThresholdWithoutReservingVoucher() {
        VoucherClaimRecord claim = claim("满减券", "25.00", "100.00", "0.00", 1);
        when(vouchers.claimByIdForUpdate(claim.claimId())).thenReturn(claim);

        assertThatThrownBy(() -> new VoucherRedemptionService(vouchers).reserve("discount-low", claim.claimId(),
                claim.accountId(), "campus", "pos-1", Instant.now(), new BigDecimal("99.99")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("threshold");

        verify(vouchers, never()).updateClaimUsage(any(), any(), org.mockito.ArgumentMatchers.anyInt());
        verify(vouchers, never()).insertRedemption(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void releaseRestoresReservedStoredValue() {
        VoucherClaimRecord claim = claim("储值券", "50.00", "0.00", "5.00", 0);
        VoucherRedemptionVO redemption = new VoucherRedemptionVO(UUID.randomUUID(), "stored-release", claim.claimId(),
                claim.campaignId(), claim.campaignName(), claim.accountId(), "campus", "pos-1", "20.00", "15.00",
                "5.00", "CNY", "PROCESSING", null);
        when(vouchers.redemptionByOperation("stored-release")).thenReturn(redemption);
        when(vouchers.claimByIdForUpdate(claim.claimId())).thenReturn(claim);
        when(vouchers.redemptionByOperationForUpdate("stored-release")).thenReturn(redemption);

        new VoucherRedemptionService(vouchers).release("stored-release");

        ArgumentCaptor<BigDecimal> amount = ArgumentCaptor.forClass(BigDecimal.class);
        verify(vouchers).updateClaimUsage(org.mockito.ArgumentMatchers.eq(claim.claimId()), amount.capture(),
                org.mockito.ArgumentMatchers.eq(0));
        assertThat(amount.getValue()).isEqualByComparingTo("20.00");
        verify(vouchers).markRedemptionReleased("stored-release");
    }

    private static VoucherClaimRecord claim(String type, String value, String threshold, String remainingAmount,
            int remainingUses) {
        return new VoucherClaimRecord(UUID.randomUUID(), "VCH-1", UUID.randomUUID(), "餐券", type,
                new BigDecimal(value), new BigDecimal(threshold), "校园消费", new BigDecimal(remainingAmount),
                remainingUses, "ACTIVE", "ACTIVE", LocalDate.now().plusDays(30), Instant.now());
    }
}
