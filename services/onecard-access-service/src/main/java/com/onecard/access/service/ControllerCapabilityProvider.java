package com.onecard.access.service;

import com.onecard.device.api.dto.ControllerAccessCapabilityVO;

import java.util.Optional;

@FunctionalInterface
public interface ControllerCapabilityProvider {

    Optional<ControllerAccessCapabilityVO> find(String tenantId, String deviceId);

    default boolean isRegistered(String tenantId, String deviceId) {
        return true;
    }
}
