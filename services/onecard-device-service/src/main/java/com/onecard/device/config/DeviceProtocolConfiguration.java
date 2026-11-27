package com.onecard.device.config;

import com.onecard.device.security.DeviceMessageVerificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
public class DeviceProtocolConfiguration {

    @Bean
    Clock deviceClock() {
        return Clock.systemUTC();
    }

    @Bean
    DeviceMessageVerificationService deviceMessageVerificationService(
            Clock deviceClock,
            @Value("${onecard.device.protocol.clock-skew-seconds:120}") long clockSkewSeconds) {
        return new DeviceMessageVerificationService(deviceClock, Duration.ofSeconds(clockSkewSeconds));
    }
}
