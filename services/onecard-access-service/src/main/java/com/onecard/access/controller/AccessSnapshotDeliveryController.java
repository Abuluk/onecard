package com.onecard.access.controller;

import com.onecard.access.service.AccessSnapshotDeliveryService;
import com.onecard.access.vo.AccessSnapshotDeliveryVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(
        name = "门禁权限快照下发",
        description = "管理员将指定门的当前权限快照排入设备下发流程，并查询投递状态。快照传输和控制器确认是异步过程，创建成功只表示已排队。")
@RequestMapping("/api/access/management/v1/tenants/{tenantId}")
@ConditionalOnProperty(name = "onecard.access.snapshot.management.enabled", havingValue = "true")
@Validated
public class AccessSnapshotDeliveryController {

    private final AccessSnapshotDeliveryService deliveryService;

    public AccessSnapshotDeliveryController(AccessSnapshotDeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @PostMapping("/doors/{doorId}/access-snapshot")
    @Operation(
            summary = "排队下发门禁权限快照",
            description = "用途：为指定门生成并排队发送最新权限快照。使用：传 tenantId、doorId 和 Idempotency-Key。响应 HTTP 202 表示已受理排队，后续用 deliveryId 查询设备投递与确认结果。")
    public ResponseEntity<Result<AccessSnapshotDeliveryVO>> queueSnapshot(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String doorId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey) {
        var delivery = deliveryService.queueForDoor(tenantId, doorId, idempotencyKey, actorId());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(Result.success(AccessSnapshotDeliveryVO.from(delivery)));
    }

    @GetMapping("/access-snapshot-deliveries/{deliveryId}")
    @Operation(
            summary = "查询权限快照下发状态",
            description = "用途：查询某次快照下发的排队、传送和设备确认状态。使用：传入排队接口返回的 deliveryId。")
    public Result<AccessSnapshotDeliveryVO> getDelivery(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable UUID deliveryId) {
        var delivery = deliveryService.find(tenantId, deliveryId);
        if (delivery == null) throw new BizException("NOT_FOUND", "Access snapshot delivery was not found");
        return Result.success(AccessSnapshotDeliveryVO.from(delivery));
    }

    private static String actorId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            var token = jwtAuthentication.getToken();
            String operator = token.getClaimAsString("operator_id");
            if (operator != null && !operator.isBlank()) return operator;
            String subject = token.getSubject();
            if (subject != null && !subject.isBlank()) return subject;
            String caller = token.getClaimAsString("azp");
            if (caller != null && !caller.isBlank()) return caller;
        }
        throw new BizException("ACCESS_DENIED", "Access snapshot caller identity is missing");
    }
}
