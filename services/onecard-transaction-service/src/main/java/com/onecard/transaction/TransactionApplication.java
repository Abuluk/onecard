package com.onecard.transaction;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import com.onecard.risk.api.RiskServiceClientFallbackFactory;
import com.onecard.account.api.AccountServiceFallbackFactory;

@SpringBootApplication
@EnableFeignClients(basePackages = {"com.onecard.transaction", "com.onecard.risk.api", "com.onecard.account.api"})
@Import({RiskServiceClientFallbackFactory.class, AccountServiceFallbackFactory.class})
public class TransactionApplication {

    public static void main(String[] args) {
        SpringApplication.run(TransactionApplication.class, args);
    }
}
