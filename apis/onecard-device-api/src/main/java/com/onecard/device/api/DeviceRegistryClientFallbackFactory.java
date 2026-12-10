package com.onecard.device.api;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceRegistryVO;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class DeviceRegistryClientFallbackFactory implements FallbackFactory<DeviceRegistryApi> {

    private static final Logger LOG = LoggerFactory.getLogger(DeviceRegistryClientFallbackFactory.class);

    @Override
    public DeviceRegistryApi create(Throwable cause) {
        RuntimeException safeStack = new RuntimeException("Device registry call failed");
        safeStack.setStackTrace(cause.getStackTrace());
        LOG.warn("Device registry fallback exceptionType={}", cause.getClass().getName(), safeStack);
        return new DeviceRegistryApi() {
            @Override
            public Result<DeviceRegistryVO> getDevice(String tenantId, String terminalId) {
                return Result.failure("DEVICE_UNAVAILABLE",
                        "Device registry is unavailable; device state remains unresolved");
            }

            @Override
            public Result<ControllerAccessCapabilityVO> getAccessCapability(String tenantId, String terminalId) {
                return Result.failure("DEVICE_UNAVAILABLE",
                        "Device capability is unavailable; controller capability remains unresolved");
            }
        };
    }
}
