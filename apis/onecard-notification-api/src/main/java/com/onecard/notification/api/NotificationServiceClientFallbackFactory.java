package com.onecard.notification.api;

import com.onecard.common.result.Result;
import com.onecard.notification.api.dto.NotificationResultVO;
import feign.FeignException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class NotificationServiceClientFallbackFactory implements FallbackFactory<NotificationServiceClient> {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationServiceClientFallbackFactory.class);

    @Override
    public NotificationServiceClient create(Throwable cause) {
        RuntimeException safeStack = new RuntimeException("Notification service call failed");
        safeStack.setStackTrace(cause.getStackTrace());
        LOG.warn("Notification service fallback exceptionType={}", cause.getClass().getName(), safeStack);
        return notificationId -> cause instanceof FeignException.NotFound
                ? Result.failure("NOT_FOUND", "Notification result was not found")
                : Result.failure("NOTIFICATION_UNAVAILABLE", "Notification result is unavailable");
    }
}
