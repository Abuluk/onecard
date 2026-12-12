package com.onecard.payment.api;

import feign.Request;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Bean;

public class PaymentAdapterReconciliationFeignConfiguration {
    @Bean
    Request.Options paymentAdapterReconciliationRequestOptions() {
        return new Request.Options(1, TimeUnit.SECONDS, 2, TimeUnit.SECONDS, true);
    }
}
