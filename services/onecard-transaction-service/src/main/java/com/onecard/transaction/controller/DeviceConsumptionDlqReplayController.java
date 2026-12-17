package com.onecard.transaction.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.service.DeviceConsumptionDlqReplayService;
import com.onecard.transaction.vo.DeviceConsumptionDlqReplayVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(
        name = "设备消费死信恢复",
        description = "供授权运维服务处理无法自动消费的设备消息。重放会重新进入幂等交易处理链路，执行前应核对原消息及历史重放状态。")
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
    @Operation(
            summary = "重放设备消费死信",
            description = "用途：将指定死信消息重新提交交易处理。使用：传入原 messageId 和 Idempotency-Key，先核对消息内容及失败原因。网络重试必须复用同一幂等键，重放不会绕过交易风控和账户规则。")
    public Result<DeviceConsumptionDlqReplayVO> replay(@PathVariable UUID messageId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey) {
        return Result.success(service.replay(messageId, idempotencyKey, callerClientId()));
    }

    @GetMapping("/{messageId}/replays/{idempotencyKey}")
    @Operation(
            summary = "查询消费死信重放状态",
            description = "用途：查看死信消息和幂等键对应的重放进度。使用：传入创建重放时使用的 messageId、idempotencyKey，确认结果后再决定是否继续运维处理。")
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
