package com.onecard.notification.api;

import com.onecard.common.result.Result;
import com.onecard.notification.api.dto.NotificationResultVO;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "onecard-notification-service", path = "/api/notifications/internal/v1",
        fallbackFactory = NotificationServiceClientFallbackFactory.class,
        configuration = NotificationServiceFeignConfiguration.class)
public interface NotificationServiceClient {
    @GetMapping("/notifications/{notificationId}")
    Result<NotificationResultVO> getResult(@PathVariable UUID notificationId);
}
