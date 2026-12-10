package com.onecard.device.api;

import com.onecard.common.result.Result;
import com.onecard.device.api.dto.AccessSnapshotCommandCreateDTO;
import com.onecard.device.api.dto.AccessSnapshotCommandVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.UUID;

@FeignClient(name = "onecard-device-service", contextId = "deviceAccessSnapshotApi",
        path = "/api/device/internal/v1/tenants",
        fallbackFactory = DeviceAccessSnapshotClientFallbackFactory.class)
public interface DeviceAccessSnapshotApi {

    @PostMapping("/{tenantId}/devices/{terminalId}/access-snapshot-commands")
    Result<AccessSnapshotCommandVO> createAccessSnapshotCommand(
            @PathVariable("tenantId") String tenantId,
            @PathVariable("terminalId") String terminalId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody AccessSnapshotCommandCreateDTO request);

    @GetMapping("/{tenantId}/devices/{terminalId}/access-snapshot-commands/{commandId}")
    Result<AccessSnapshotCommandVO> getAccessSnapshotCommand(
            @PathVariable("tenantId") String tenantId,
            @PathVariable("terminalId") String terminalId,
            @PathVariable("commandId") UUID commandId);
}
