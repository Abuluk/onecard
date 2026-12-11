package com.onecard.device.api;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandDTO;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class DeviceSigningKeyRotationClientFallbackFactory
        implements FallbackFactory<DeviceSigningKeyRotationApi> {

    private static final Logger LOG = LoggerFactory.getLogger(DeviceSigningKeyRotationClientFallbackFactory.class);

    @Override
    public DeviceSigningKeyRotationApi create(Throwable cause) {
        RuntimeException safeStack = new RuntimeException("Device signing key rotation call failed");
        safeStack.setStackTrace(cause.getStackTrace());
        LOG.warn("Device signing key rotation fallback exceptionType={}", cause.getClass().getName(), safeStack);
        return new DeviceSigningKeyRotationApi() {
            @Override
            public Result<AccessSigningKeyRotationCommandVO> createSigningKeyRotationCommand(String tenantId,
                    String terminalId, String idempotencyKey, AccessSigningKeyRotationCommandDTO request) {
                return Result.failure("DEVICE_UNAVAILABLE", "Signing key rotation command is unavailable");
            }

            @Override
            public Result<AccessSigningKeyRotationCommandVO> getSigningKeyRotationCommand(String tenantId,
                    String terminalId, UUID commandId) {
                return Result.failure("DEVICE_UNAVAILABLE", "Signing key rotation status is unavailable");
            }
        };
    }
}
