package com.onecard.access.controller;

import com.onecard.access.convert.AccessDoorPolicyConvert;
import com.onecard.access.dto.DoorAssetDTO;
import com.onecard.access.dto.DoorPolicyDTO;
import com.onecard.access.entity.DoorType;
import com.onecard.access.service.DoorPolicyService;
import com.onecard.access.vo.DoorAssetVO;
import com.onecard.access.vo.DoorPolicyVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/access/management/v1/tenants/{tenantId}")
@ConditionalOnProperty(name = "onecard.access.door-policy.management.enabled", havingValue = "true")
@Validated
public class DoorPolicyManagementController {

    private final DoorPolicyService service;

    public DoorPolicyManagementController(DoorPolicyService service) {
        this.service = service;
    }

    @PutMapping("/doors/{doorId}")
    public Result<DoorAssetVO> saveDoorAsset(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String doorId,
            @RequestParam @NotBlank @Size(max = 128) String securityZone,
            @Valid @RequestBody DoorAssetDTO request) {
        var asset = AccessDoorPolicyConvert.toAsset(tenantId, doorId, securityZone, request);
        return Result.success(AccessDoorPolicyConvert.toAssetVO(service.saveDoorAsset(asset, actorId())));
    }

    @PostMapping("/door-policies")
    public ResponseEntity<Result<DoorPolicyVO>> saveDraft(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody DoorPolicyDTO request) {
        var draft = AccessDoorPolicyConvert.toPolicy(tenantId, request);
        DoorPolicyVO response = AccessDoorPolicyConvert.toPolicyVO(
                service.saveDraft(draft, idempotencyKey, actorId()));
        return ResponseEntity.status(201).body(Result.success(response));
    }

    @PutMapping("/door-policies/{doorType}/{securityZone}/{policyVersion}/publication")
    public Result<DoorPolicyVO> publish(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable DoorType doorType,
            @PathVariable @NotBlank @Size(max = 128) String securityZone,
            @PathVariable @Positive long policyVersion) {
        return Result.success(AccessDoorPolicyConvert.toPolicyVO(
                service.publish(tenantId, doorType, securityZone, policyVersion, actorId())));
    }

    @PutMapping("/door-policies/{doorType}/{securityZone}/{policyVersion}/revocation")
    public Result<Void> revoke(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable DoorType doorType,
            @PathVariable @NotBlank @Size(max = 128) String securityZone,
            @PathVariable @Positive long policyVersion) {
        service.revoke(tenantId, doorType, securityZone, policyVersion, actorId());
        return Result.success(null);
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
        throw new BizException("ACCESS_DENIED", "Door policy caller identity is missing");
    }
}
