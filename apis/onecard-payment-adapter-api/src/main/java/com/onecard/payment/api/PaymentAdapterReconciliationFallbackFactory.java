package com.onecard.payment.api;

import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotPageVO;
import feign.FeignException;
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
        return query -> cause instanceof FeignException.Forbidden
                ? Result.failure("ACCESS_DENIED", "Payment reconciliation snapshot access is denied")
                : unavailable();
    }

    private static Result<PaymentReconciliationSnapshotPageVO> unavailable() {
        return Result.failure("PAYMENT_ADAPTER_UNAVAILABLE", "Payment reconciliation snapshots are unavailable");
    }
}
