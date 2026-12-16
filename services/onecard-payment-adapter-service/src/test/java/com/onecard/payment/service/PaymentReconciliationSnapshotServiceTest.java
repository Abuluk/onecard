package com.onecard.payment.service;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.mapper.PaymentChannelAttemptMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentReconciliationSnapshotServiceTest {
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");

    @Test
    void returnsAStablePageAndReportsTheSnapshotCompletionBoundary() {
        PaymentIntentMapper mapper = mock(PaymentIntentMapper.class);
        PaymentChannelAttemptMapper attempts = mock(PaymentChannelAttemptMapper.class);
        PaymentRefundMapper refunds = mock(PaymentRefundMapper.class);
        UUID paymentId = UUID.randomUUID();
        Instant snapshotAt = TO;
        PaymentReconciliationSnapshotQuery query = new PaymentReconciliationSnapshotQuery(
                "ALIPAY_PRECREATE_DEV", FROM, TO, null, 1, snapshotAt);
        PaymentIntent payment = payment(paymentId, "payment-operation-1");
        when(mapper.findForReconciliation(query, 2)).thenReturn(
                new PaymentIntentMapper.ReconciliationSnapshotRead(snapshotAt, List.of(payment)));
        when(attempts.firstSuccessfulResponses(List.of(paymentId), snapshotAt))
                .thenReturn(Map.of(paymentId, Instant.parse("2026-12-12T08:00:00Z")));
        when(refunds.findForReconciliation(List.of(paymentId), FROM, TO, snapshotAt)).thenReturn(List.of());

        PaymentIntentService service = service(mapper, attempts, refunds);

        var page = service.reconciliationSnapshots(query);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().getFirst().operationId()).isEqualTo("payment-operation-1");
        assertThat(page.nextPaymentId()).isNull();
        assertThat(page.hasMore()).isFalse();
        assertThat(page.snapshotAt()).isEqualTo(snapshotAt);
        assertThat(page.completeThrough()).isEqualTo(TO);
        assertThat(page.complete()).isTrue();
    }

    @Test
    void rejectsContinuationWithoutTheOriginalSnapshotWatermark() {
        PaymentIntentService service = service(mock(PaymentIntentMapper.class),
                mock(PaymentChannelAttemptMapper.class), mock(PaymentRefundMapper.class));
        PaymentReconciliationSnapshotQuery query = new PaymentReconciliationSnapshotQuery(
                "ALIPAY_PRECREATE_DEV", FROM, TO, UUID.randomUUID(), 100, null);

        assertThatThrownBy(() -> service.reconciliationSnapshots(query))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).getCode())
                        .isEqualTo("RECONCILIATION_CURSOR_INVALID"));
    }

    private static PaymentIntentService service(PaymentIntentMapper mapper,
            PaymentChannelAttemptMapper attempts, PaymentRefundMapper refunds) {
        return new PaymentIntentService(mapper, mock(PaymentChannelRegistry.class), attempts,
                mock(PaymentCreditService.class), refunds,
                Clock.fixed(TO, ZoneOffset.UTC));
    }

    private static PaymentIntent payment(UUID paymentId, String operationId) {
        return new PaymentIntent(paymentId, operationId, UUID.randomUUID(), new BigDecimal("0.01"),
                PaymentCreditCurrency.CNY, "ALIPAY_PRECREATE_DEV", "merchant-1", "trade-1",
                PaymentPlatformStatus.SUCCEEDED, PaymentChannelStatus.SUCCEEDED, PaymentAccountStatus.POSTED,
                com.onecard.payment.api.dto.PaymentRefundStatus.NOT_REQUESTED,
                PaymentClearingStatus.UNMATCHED, UUID.randomUUID(), null, "a".repeat(64),
                TO.plusSeconds(3600), FROM, TO, null);
    }
}
