package com.onecard.device;

import com.onecard.account.api.AccountServiceFallbackFactory;
import com.onecard.access.api.AccessDeviceEventFallbackFactory;
import com.onecard.transaction.api.TransactionServiceClientFallbackFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

@OpenAPIDefinition(info = @Info(title = "OneCard Device Service", version = "1.0.0"))
@SpringBootApplication
@EnableFeignClients(basePackages = {"com.onecard.account.api", "com.onecard.transaction.api",
        "com.onecard.access.api"})
@Import({AccountServiceFallbackFactory.class, TransactionServiceClientFallbackFactory.class,
        AccessDeviceEventFallbackFactory.class})
@EnableScheduling
public class DeviceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeviceApplication.class, args);
    }
}
