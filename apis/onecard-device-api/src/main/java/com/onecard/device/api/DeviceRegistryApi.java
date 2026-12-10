package com.onecard.device.api;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceRegistryVO;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "onecard-device-service", path = "/api/device/internal/v1/tenants",
        fallbackFactory = DeviceRegistryClientFallbackFactory.class,
        configuration = DeviceRegistryFeignConfiguration.class)
public interface DeviceRegistryApi {

    @GetMapping("/{tenantId}/devices/{terminalId}")
    Result<DeviceRegistryVO> getDevice(@PathVariable("tenantId") String tenantId,
            @PathVariable("terminalId") String terminalId);

    @GetMapping("/{tenantId}/devices/{terminalId}/access-capability")
    Result<ControllerAccessCapabilityVO> getAccessCapability(@PathVariable("tenantId") String tenantId,
            @PathVariable("terminalId") String terminalId);
}
