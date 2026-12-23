package com.onecard.access.api;

import com.onecard.access.api.dto.DeviceAccessEventReceiptVO;
import com.onecard.common.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class AccessDeviceEventFallbackFactory implements FallbackFactory<AccessDeviceEventApi> {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccessDeviceEventFallbackFactory.class);

    @Override
    public AccessDeviceEventApi create(Throwable cause) {
        RuntimeException safeStack = new RuntimeException("Access device event ingestion call failed");
        safeStack.setStackTrace(cause.getStackTrace());
        LOGGER.warn("Access device event fallback exceptionType={}", cause.getClass().getName(), safeStack);
        return (tenantId, timestamp, bodyDigest, signature, event) -> Result.failure("ACCESS_SERVICE_UNAVAILABLE",
                "Door event ingestion is unavailable and will be retried");
    }
}
