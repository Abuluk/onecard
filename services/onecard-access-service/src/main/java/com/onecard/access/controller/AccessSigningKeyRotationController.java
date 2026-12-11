package com.onecard.access.controller;

import com.onecard.access.service.AccessSigningKeyRotationService;
import com.onecard.access.service.AccessSigningKeyRotationException;
import com.onecard.access.vo.AccessSigningKeyRotationVO;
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
@RequestMapping("/api/access/management/v1/tenants/{tenantId}/signing-key-rotations")
@ConditionalOnProperty(name = "onecard.access.signing-key-rotation.enabled", havingValue = "true")
@Validated
public class AccessSigningKeyRotationController {

    private final AccessSigningKeyRotationService rotationService;

    public AccessSigningKeyRotationController(AccessSigningKeyRotationService rotationService) {
        this.rotationService = rotationService;
    }

    @PostMapping
    public ResponseEntity<Result<AccessSigningKeyRotationVO>> start(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey) {
        AccessSigningKeyRotationVO rotation = rotationService.start(tenantId, idempotencyKey, actorId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Result.success(rotation));
    }

    @GetMapping("/{rotationId}")
    public Result<AccessSigningKeyRotationVO> get(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable UUID rotationId) {
        AccessSigningKeyRotationVO rotation = rotationService.find(tenantId, rotationId);
        if (rotation == null) {
            throw new AccessSigningKeyRotationException("NOT_FOUND", HttpStatus.NOT_FOUND,
                    "Signing key rotation was not found");
        }
        return Result.success(rotation);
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
        throw new BizException("ACCESS_DENIED", "Signing key rotation caller identity is missing");
    }
}
