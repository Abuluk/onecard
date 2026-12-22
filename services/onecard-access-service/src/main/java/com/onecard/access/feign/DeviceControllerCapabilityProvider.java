package com.onecard.access.feign;

import com.onecard.access.service.ControllerCapabilityProvider;
import com.onecard.device.api.DeviceRegistryApi;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class DeviceControllerCapabilityProvider implements ControllerCapabilityProvider {

    private final DeviceRegistryApi deviceRegistryApi;

    public DeviceControllerCapabilityProvider(DeviceRegistryApi deviceRegistryApi) {
        this.deviceRegistryApi = deviceRegistryApi;
    }

    @Override
    public Optional<ControllerAccessCapabilityVO> find(String tenantId, String deviceId) {
        if (tenantId == null || deviceId == null) return Optional.empty();
        var result = deviceRegistryApi.getAccessCapability(tenantId, deviceId);
        if (result == null || !"SUCCESS".equals(result.code())) return Optional.empty();
        return Optional.ofNullable(result.data());
    }

    @Override
    public boolean isRegistered(String tenantId, String deviceId) {
        if (tenantId == null || deviceId == null || deviceId.isBlank()) return false;
        var result = deviceRegistryApi.getDevice(tenantId, deviceId);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) return false;
        return result.data().status() == com.onecard.device.api.dto.DeviceStatus.REGISTERED
                || result.data().status() == com.onecard.device.api.dto.DeviceStatus.ACTIVE;
    }
}
