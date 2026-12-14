package com.onecard.notification.api;

import feign.Request;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Bean;

public class NotificationServiceFeignConfiguration {
    @Bean
    Request.Options notificationServiceRequestOptions() {
        return new Request.Options(1, TimeUnit.SECONDS, 2, TimeUnit.SECONDS, true);
    }
}
