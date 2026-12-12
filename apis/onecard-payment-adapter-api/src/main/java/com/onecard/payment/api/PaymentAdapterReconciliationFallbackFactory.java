package com.onecard.payment.api;

import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import feign.FeignException;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;

public class PaymentAdapterReconciliationFallbackFactory
        implements FallbackFactory<PaymentAdapterReconciliationClient> {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentAdapterReconciliationFallbackFactory.class);

    @Override
    public PaymentAdapterReconciliationClient create(Throwable cause) {
        LOG.warn("Payment adapter reconciliation fallback exceptionType={}", cause.getClass().getName(),
                new RuntimeException("Payment reconciliation snapshot request failed", cause));
        return (channelId, from, to) -> cause instanceof FeignException.Forbidden
                ? Result.failure("ACCESS_DENIED", "Payment reconciliation snapshot access is denied")
                : unavailable();
    }

    private static Result<List<PaymentReconciliationSnapshotVO>> unavailable() {
        return Result.failure("PAYMENT_ADAPTER_UNAVAILABLE", "Payment reconciliation snapshots are unavailable");
    }
}
