package com.onecard.transaction.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.service.DeviceConsumptionDlqReplayService;
import com.onecard.transaction.vo.DeviceConsumptionDlqReplayVO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/transactions/internal/v1/device-consumption-dlq")
@Validated
@ConditionalOnProperty(name = {"onecard.transaction.api.enabled",
        "onecard.transaction.device-consumer.dlq-replay.enabled"}, havingValue = "true")
public class DeviceConsumptionDlqReplayController {

    private final DeviceConsumptionDlqReplayService service;

    public DeviceConsumptionDlqReplayController(DeviceConsumptionDlqReplayService service) {
        this.service = service;
    }

    @PostMapping("/{messageId}/replays")
    public Result<DeviceConsumptionDlqReplayVO> replay(@PathVariable UUID messageId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey) {
        return Result.success(service.replay(messageId, idempotencyKey, callerClientId()));
    }

    @GetMapping("/{messageId}/replays/{idempotencyKey}")
    public Result<DeviceConsumptionDlqReplayVO> get(@PathVariable UUID messageId,
            @PathVariable @NotBlank @Size(min = 8, max = 128) @Pattern(regexp = "^[A-Za-z0-9._:-]+$")
            String idempotencyKey) {
        callerClientId();
        return Result.success(service.get(messageId, idempotencyKey));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String clientId = jwtAuthentication.getToken().getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "DLQ replay caller identity is missing");
    }
}
