package com.onecard.payment.api;

import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import java.time.Instant;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "onecard-payment-adapter-service", contextId = "paymentAdapterReconciliationClient",
        path = "/api/payment-adapter/internal/v1", fallbackFactory = PaymentAdapterReconciliationFallbackFactory.class,
        configuration = PaymentAdapterReconciliationFeignConfiguration.class)
public interface PaymentAdapterReconciliationClient {
    @GetMapping("/reconciliation/snapshots")
    Result<List<PaymentReconciliationSnapshotVO>> findSnapshots(@RequestParam String channelId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to);
}
