package com.onecard.access.controller;

import com.onecard.access.service.AccessSnapshotDeliveryService;
import com.onecard.access.vo.AccessSnapshotDeliveryVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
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
@RequestMapping("/api/access/management/v1/tenants/{tenantId}")
@ConditionalOnProperty(name = "onecard.access.snapshot.management.enabled", havingValue = "true")
@Validated
public class AccessSnapshotDeliveryController {

    private final AccessSnapshotDeliveryService deliveryService;

    public AccessSnapshotDeliveryController(AccessSnapshotDeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @PostMapping("/doors/{doorId}/access-snapshot")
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
