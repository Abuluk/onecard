package com.onecard.device.api;

import feign.Request;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.TimeUnit;

public class DeviceRegistryFeignConfiguration {

    @Bean
    Request.Options deviceRegistryRequestOptions() {
        return new Request.Options(1, TimeUnit.SECONDS, 2, TimeUnit.SECONDS, true);
    }
}
