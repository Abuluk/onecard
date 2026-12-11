package com.onecard.device.api;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandDTO;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.UUID;

@FeignClient(name = "onecard-device-service", contextId = "deviceSigningKeyRotationApi",
        path = "/api/device/internal/v1/tenants",
        fallbackFactory = DeviceSigningKeyRotationClientFallbackFactory.class)
public interface DeviceSigningKeyRotationApi {

    @PostMapping("/{tenantId}/devices/{terminalId}/signing-key-rotation-commands")
    Result<AccessSigningKeyRotationCommandVO> createSigningKeyRotationCommand(
            @PathVariable("tenantId") String tenantId,
            @PathVariable("terminalId") String terminalId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody AccessSigningKeyRotationCommandDTO request);

    @GetMapping("/{tenantId}/devices/{terminalId}/signing-key-rotation-commands/{commandId}")
    Result<AccessSigningKeyRotationCommandVO> getSigningKeyRotationCommand(
            @PathVariable("tenantId") String tenantId,
            @PathVariable("terminalId") String terminalId,
            @PathVariable("commandId") UUID commandId);
}
