package com.onecard.device.config;

import com.onecard.device.filter.DeviceProtocolMetricsFilter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration(proxyBeanMethods = false)
public class DeviceProtocolMetricsConfiguration {

    @Bean
    FilterRegistrationBean<DeviceProtocolMetricsFilter> deviceProtocolMetricsFilter(
            ObjectProvider<MeterRegistry> meterRegistry) {
        FilterRegistrationBean<DeviceProtocolMetricsFilter> registration = new FilterRegistrationBean<>(
                new DeviceProtocolMetricsFilter(meterRegistry));
        registration.addUrlPatterns("/api/device/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
