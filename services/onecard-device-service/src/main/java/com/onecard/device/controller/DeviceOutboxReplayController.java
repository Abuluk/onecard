package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.onecard.device.service.DeviceOutboxReplayOutcome;
import com.onecard.device.service.DeviceOutboxReplayService;
import com.onecard.device.vo.DeviceOutboxReplayVO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@Tag(
        name = "设备事件补发",
        description = "管理侧对指定设备的可靠事件 outbox 记录执行受控补发。补发前先确认原投递失败原因和下游处理状态，避免重复业务处理。")
@RequestMapping("/api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/outbox")
@Validated
@ConditionalOnProperty(name = {"onecard.device.registry.enabled", "onecard.device.outbox.enabled"},
        havingValue = "true")
public class DeviceOutboxReplayController {

    private final DeviceOutboxReplayService service;

    public DeviceOutboxReplayController(DeviceOutboxReplayService service) {
        this.service = service;
    }

    @PostMapping("/{eventId}/replays")
    @Operation(
            summary = "补发设备 outbox 事件",
            description = "用途：重新投递指定设备事件到其业务消费者。使用：传 tenantId、terminalId、eventId 和幂等键，先检查历史投递结果。消费者仍须按事件标识幂等处理。")
    public ResponseEntity<Result<DeviceOutboxReplayVO>> replay(
            @PathVariable @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable UUID eventId,
            @RequestHeader(value = "Idempotency-Key", required = false) @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @RequestBody(required = false) @Size(max = 0) Map<String, Object> requestBody) {
        DeviceOutboxReplayOutcome outcome = service.replay(tenantId, terminalId, eventId, idempotencyKey,
                callerClientId());
        HttpStatus status = outcome.accepted() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(Result.success(outcome.replay()));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String clientId = jwtAuthentication.getToken().getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "Device outbox replay caller identity is missing");
    }
}
