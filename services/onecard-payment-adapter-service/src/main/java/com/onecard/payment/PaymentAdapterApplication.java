package com.onecard.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import com.onecard.account.api.AccountServiceFallbackFactory;
import com.onecard.transaction.api.TransactionServiceClientFallbackFactory;
import com.onecard.clearing.api.ClearingServiceFallbackFactory;
import com.onecard.payment.config.PaymentChannelProperties;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

@OpenAPIDefinition(info = @Info(title = "OneCard Payment Adapter Service", version = "1.0.0"))
@SecurityScheme(name = "serviceBearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SpringBootApplication
@EnableFeignClients(basePackages = {"com.onecard.account.api", "com.onecard.transaction.api", "com.onecard.clearing.api"})
@EnableConfigurationProperties(PaymentChannelProperties.class)
@Import({AccountServiceFallbackFactory.class, TransactionServiceClientFallbackFactory.class, ClearingServiceFallbackFactory.class})
public class PaymentAdapterApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentAdapterApplication.class, args);
    }
}
