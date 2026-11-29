package com.onecard.device.config;

import com.onecard.device.mapper.DeviceCommandMapper;
import com.onecard.device.service.DeviceCommandLifecycleService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.device.command.lifecycle.enabled", havingValue = "true")
public class DeviceCommandLifecycleConfiguration {

    @Bean
    DeviceCommandLifecycleService deviceCommandLifecycleService(DeviceCommandMapper commandMapper, Clock deviceClock) {
        return new DeviceCommandLifecycleService(commandMapper, deviceClock);
    }
}
