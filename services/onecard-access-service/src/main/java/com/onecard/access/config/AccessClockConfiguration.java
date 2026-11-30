package com.onecard.access.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
public class AccessClockConfiguration {

    @Bean
    Clock accessClock() {
        return Clock.systemUTC();
    }
}
