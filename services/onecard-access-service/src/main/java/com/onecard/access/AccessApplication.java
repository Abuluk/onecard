package com.onecard.access;

import com.onecard.device.api.DeviceRegistryClientFallbackFactory;
import com.onecard.device.api.DeviceAccessSnapshotClientFallbackFactory;
import com.onecard.access.config.AccessDeviceRegistryFeignConfiguration;
import com.onecard.access.config.AccessSnapshotSigningProperties;
import com.onecard.access.exception.AccessApiExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

@OpenAPIDefinition(info = @Info(title = "OneCard Access Service", version = "1.0.0"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SpringBootApplication
@EnableFeignClients(basePackages = "com.onecard.device.api",
        defaultConfiguration = AccessDeviceRegistryFeignConfiguration.class)
@Import({DeviceRegistryClientFallbackFactory.class, DeviceAccessSnapshotClientFallbackFactory.class,
        AccessApiExceptionHandler.class})
@EnableConfigurationProperties({com.onecard.access.config.AccessDeviceRegistryProperties.class,
        AccessSnapshotSigningProperties.class})
public class AccessApplication {

    public static void main(String[] args) {
        SpringApplication.run(AccessApplication.class, args);
    }
}
