package com.onecard.payment.api;

import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotPageVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "onecard-payment-adapter-service", contextId = "paymentAdapterReconciliationClient",
        path = "/api/payment-adapter/internal/v1", fallbackFactory = PaymentAdapterReconciliationFallbackFactory.class,
        configuration = PaymentAdapterReconciliationFeignConfiguration.class)
public interface PaymentAdapterReconciliationClient {
    @GetMapping("/reconciliation/snapshots")
    Result<PaymentReconciliationSnapshotPageVO> findSnapshots(@SpringQueryMap PaymentReconciliationSnapshotQuery query);
}
