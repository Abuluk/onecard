package com.onecard.clearing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import com.onecard.payment.api.PaymentAdapterReconciliationFallbackFactory;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

@OpenAPIDefinition(info = @Info(title = "OneCard Clearing Service", version = "1.0.0"))
@SpringBootApplication
@EnableFeignClients(basePackages = {"com.onecard.clearing.api", "com.onecard.payment.api"})
@Import(PaymentAdapterReconciliationFallbackFactory.class)
public class ClearingApplication {

    public static void main(String[] args) {
        SpringApplication.run(ClearingApplication.class, args);
    }
}
