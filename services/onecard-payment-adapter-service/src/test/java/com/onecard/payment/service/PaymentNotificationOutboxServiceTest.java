package com.onecard.payment.service;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.mapper.PaymentNotificationOutboxMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.json.JsonMapper;

class PaymentNotificationOutboxServiceTest {
    @Test
    void recordsPaymentStatusWithStableEventIdentity() {
        PaymentNotificationOutboxMapper mapper = Mockito.mock(PaymentNotificationOutboxMapper.class);
        UUID paymentId = UUID.randomUUID();
        when(mapper.nextVersion(paymentId.toString())).thenReturn(1L);
        PaymentNotificationOutboxService service = new PaymentNotificationOutboxService(mapper,
                JsonMapper.builder().build(), Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC), "tenant-a");
        PaymentIntent payment = new PaymentIntent(paymentId, "operation-1", UUID.randomUUID(), new BigDecimal("10.00"),
                PaymentCreditCurrency.CNY, "ALIPAY", "merchant-1", "channel-1", PaymentPlatformStatus.SUCCEEDED,
                PaymentChannelStatus.SUCCEEDED, PaymentAccountStatus.POSTED, PaymentRefundStatus.NOT_REQUESTED,
                PaymentClearingStatus.UNMATCHED, UUID.randomUUID(), null, "digest", Instant.parse("2026-12-16T00:00:00Z"),
                Instant.parse("2026-12-15T00:00:00Z"), Instant.parse("2026-12-15T00:00:00Z"), null);

        service.record(payment);

        verify(mapper).insert(eq("payment-notification:" + paymentId + ":1"), eq(paymentId.toString()), eq(1L),
                Mockito.contains("PAYMENT_STATUS"), Mockito.any());
    }
}
