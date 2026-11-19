package com.onecard.risk;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import com.onecard.account.api.AccountServiceFallbackFactory;

@SpringBootApplication
@EnableFeignClients(basePackages = "com.onecard.account.api")
@Import(AccountServiceFallbackFactory.class)
public class RiskApplication {

    public static void main(String[] args) {
        SpringApplication.run(RiskApplication.class, args);
    }
}
