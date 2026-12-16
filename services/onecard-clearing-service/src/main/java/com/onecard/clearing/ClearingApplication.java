package com.onecard.clearing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import com.onecard.payment.api.PaymentAdapterReconciliationFallbackFactory;
import com.onecard.account.api.AccountServiceFallbackFactory;
import com.onecard.transaction.api.TransactionServiceClientFallbackFactory;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.scheduling.annotation.EnableScheduling;

@OpenAPIDefinition(info = @Info(title = "OneCard Clearing Service", version = "1.0.0"))
@SpringBootApplication
@EnableScheduling
@EnableFeignClients(basePackages = {"com.onecard.payment.api",
        "com.onecard.account.api", "com.onecard.transaction.api"})
@Import({PaymentAdapterReconciliationFallbackFactory.class, AccountServiceFallbackFactory.class,
        TransactionServiceClientFallbackFactory.class})
public class ClearingApplication {

    public static void main(String[] args) {
        SpringApplication.run(ClearingApplication.class, args);
    }
}
