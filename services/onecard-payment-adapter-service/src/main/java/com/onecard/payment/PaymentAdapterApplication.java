package com.onecard.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import com.onecard.account.api.AccountServiceFallbackFactory;
import com.onecard.transaction.api.TransactionServiceClientFallbackFactory;

@SpringBootApplication
@EnableFeignClients(basePackages = {"com.onecard.account.api", "com.onecard.transaction.api"})
@Import({AccountServiceFallbackFactory.class, TransactionServiceClientFallbackFactory.class})
public class PaymentAdapterApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentAdapterApplication.class, args);
    }
}
