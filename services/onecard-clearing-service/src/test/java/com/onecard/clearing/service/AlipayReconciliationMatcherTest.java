package com.onecard.clearing.service;

import com.onecard.clearing.entity.AlipayTradeBillRow;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentReconciliationRefundVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AlipayReconciliationMatcherTest {
    private static final Instant FROM = Instant.parse("2026-12-11T16:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-12T16:00:00Z");
    private static final LocalDateTime PROVIDER_COMPLETED_AT = LocalDateTime.parse("2026-12-12T08:00:00");
    private final AlipayReconciliationMatcher matcher = new AlipayReconciliationMatcher();

    @Test
    void matchesPaidAndRefundRowsAndIsStableAcrossRuns() {
        UUID paymentId = UUID.randomUUID();
        UUID refundId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO payment = new PaymentReconciliationSnapshotVO(paymentId, "payment-operation-1",
                UUID.randomUUID(), "merchant-1", "trade-1", "0.01", PaymentCreditCurrency.CNY,
                Instant.parse("2026-12-12T08:00:00Z"), PaymentPlatformStatus.SUCCEEDED,
                PaymentAccountStatus.POSTED, UUID.randomUUID(), List.of(new PaymentReconciliationRefundVO(refundId,
                        "refund-1", "payment-refund-" + refundId, "0.01", PaymentRefundStatus.REVERSED, PaymentAccountStatus.POSTED,
                        Instant.parse("2026-12-12T08:10:00Z"))));
        List<AlipayTradeBillRow> rows = List.of(
                new AlipayTradeBillRow(3, "trade-1", "merchant-1", "交易", new BigDecimal("0.01"),
                        BigDecimal.ZERO, null, PROVIDER_COMPLETED_AT),
                new AlipayTradeBillRow(4, "trade-1", "merchant-1", "退款", new BigDecimal("0.01"),
                        BigDecimal.ZERO, "refund-1", PROVIDER_COMPLETED_AT));

        var first = matcher.match(UUID.randomUUID(), rows, List.of(payment), FROM, TO);
        var second = matcher.match(UUID.randomUUID(), rows, List.of(payment), FROM, TO);

        assertThat(first).extracting(row -> row.matchStatus()).containsExactly("MATCHED", "MATCHED");
        assertThat(first).extracting(row -> row.paymentId()).containsOnly(paymentId);
        assertThat(first.get(1).refundId()).isEqualTo(refundId);
        assertThat(first).extracting(row -> row.accountOperationId()).containsExactly(
                "payment-operation-1", "payment-refund-" + refundId);
        assertThat(second).isEqualTo(first);
    }

    @Test
    void classifiesAmountMismatchDuplicateAndMissingProviderRows() {
        UUID paymentId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO payment = new PaymentReconciliationSnapshotVO(paymentId, "payment-operation-1",
                UUID.randomUUID(), "merchant-1", "trade-1", "0.01", PaymentCreditCurrency.CNY,
                Instant.parse("2026-12-12T08:00:00Z"), PaymentPlatformStatus.SUCCEEDED,
                PaymentAccountStatus.POSTED, UUID.randomUUID(), List.of());
        List<AlipayTradeBillRow> rows = List.of(
                new AlipayTradeBillRow(3, "trade-1", "merchant-1", "交易", new BigDecimal("0.02"),
                        BigDecimal.ZERO, null, PROVIDER_COMPLETED_AT),
                new AlipayTradeBillRow(4, "trade-1", "merchant-1", "交易", new BigDecimal("0.02"),
                        BigDecimal.ZERO, null, PROVIDER_COMPLETED_AT));

        var result = matcher.match(UUID.randomUUID(), rows, List.of(payment), FROM, TO);

        assertThat(result).extracting(row -> row.differenceCode()).containsExactly(
                "AMOUNT_MISMATCH", "DUPLICATE_PROVIDER_ENTRY");
        assertThat(matcher.match(UUID.randomUUID(), List.of(), List.of(payment), FROM, TO))
                .extracting(row -> row.differenceCode()).containsExactly("MISSING_PROVIDER_ENTRY");
    }

    @Test
    void routesUnknownBusinessTypesAndUnmatchedRefundsToManualReview() {
        List<AlipayTradeBillRow> rows = List.of(
                new AlipayTradeBillRow(3, "trade-1", "merchant-1", "收费", new BigDecimal("0.01"),
                        BigDecimal.ZERO, null, null),
                new AlipayTradeBillRow(4, "trade-1", "merchant-1", "退款", new BigDecimal("0.01"),
                        BigDecimal.ZERO, "unknown-refund", PROVIDER_COMPLETED_AT));

        var result = matcher.match(UUID.randomUUID(), rows, List.of(), FROM, TO);

        assertThat(result).extracting(row -> row.differenceCode())
                .containsExactly("UNSUPPORTED_BUSINESS_TYPE", "UNMATCHED_PROVIDER_REFUND");
    }

    @Test
    void classifiesPaymentStateAndLateRefundDifferencesWithoutPostingCorrections() {
        UUID paymentId = UUID.randomUUID();
        UUID refundId = UUID.randomUUID();
        PaymentReconciliationSnapshotVO payment = new PaymentReconciliationSnapshotVO(paymentId,
                "payment-operation-1", UUID.randomUUID(), "merchant-1", "trade-1", "0.01", PaymentCreditCurrency.CNY,
                Instant.parse("2026-12-12T08:00:00Z"), PaymentPlatformStatus.SUCCEEDED,
                PaymentAccountStatus.UNKNOWN, UUID.randomUUID(), List.of(new PaymentReconciliationRefundVO(refundId,
                        "refund-1", "payment-refund-" + refundId, "0.01", PaymentRefundStatus.REVERSED,
                        PaymentAccountStatus.POSTED, TO.plusSeconds(1))));
        List<AlipayTradeBillRow> rows = List.of(
                new AlipayTradeBillRow(3, "trade-1", "merchant-1", "交易", new BigDecimal("0.01"),
                        BigDecimal.ZERO, null, PROVIDER_COMPLETED_AT),
                new AlipayTradeBillRow(4, "trade-1", "merchant-1", "退款", new BigDecimal("0.01"),
                        BigDecimal.ZERO, "refund-1", PROVIDER_COMPLETED_AT));

        var result = matcher.match(UUID.randomUUID(), rows, List.of(payment), FROM, TO);

        assertThat(result).extracting(row -> row.differenceCode())
                .containsExactly("PAYMENT_STATE_MISMATCH", "REFUND_DATE_MISMATCH");
        assertThat(result).extracting(row -> row.accountOperationId())
                .containsExactly("payment-operation-1", "payment-refund-" + refundId);
    }

    @Test
    void rejectsProviderRowsOutsideTheShanghaiBusinessDay() {
        AlipayTradeBillRow row = new AlipayTradeBillRow(3, "trade-1", "merchant-1", "交易",
                new BigDecimal("0.01"), BigDecimal.ZERO, null, LocalDateTime.parse("2026-12-13T00:00:00"));

        var result = matcher.match(UUID.randomUUID(), List.of(row), List.of(), FROM, TO);

        assertThat(result).singleElement().satisfies(match -> {
            assertThat(match.matchStatus()).isEqualTo("DIFFERENCE");
            assertThat(match.differenceCode()).isEqualTo("PROVIDER_DATE_MISMATCH");
        });
    }

    @Test
    void classifiesProviderRowsWithoutCompletionTime() {
        AlipayTradeBillRow row = new AlipayTradeBillRow(3, "trade-1", "merchant-1", "交易",
                new BigDecimal("0.01"), BigDecimal.ZERO, null, null);

        var result = matcher.match(UUID.randomUUID(), List.of(row), List.of(), FROM, TO);

        assertThat(result).singleElement().satisfies(match ->
                assertThat(match.differenceCode()).isEqualTo("PROVIDER_COMPLETION_TIME_MISSING"));
    }
}
