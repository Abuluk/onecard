package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandDTO;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandVO;
import com.onecard.device.dto.CreateDeviceCommandDTO;
import com.onecard.device.service.DeviceCommandService;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

@RestController
@RequestMapping("/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}/signing-key-rotation-commands")
@ConditionalOnProperty(name = {"onecard.device.registry.enabled", "onecard.device.signing-key-rotation.enabled"},
        havingValue = "true")
@Validated
public class DeviceSigningKeyRotationCommandController {

    private final DeviceCommandService commandService;
    private final JsonMapper jsonMapper;

    public DeviceSigningKeyRotationCommandController(DeviceCommandService commandService, JsonMapper jsonMapper) {
        this.commandService = commandService;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping
    public ResponseEntity<Result<AccessSigningKeyRotationCommandVO>> create(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody AccessSigningKeyRotationCommandDTO request) {
        var payload = jsonMapper.createObjectNode();
        payload.put("rotationId", request.rotationId().toString());
        payload.put("action", request.action().name());
        payload.put("previousKeyId", request.previousKeyId());
        payload.put("replacementKeyId", request.replacementKeyId());
        payload.put("signatureAlgorithm", request.signatureAlgorithm());
        payload.put("replacementPublicKeyX509Base64", request.replacementPublicKeyX509Base64());
        payload.put("previousKeyAcceptUntil", request.previousKeyAcceptUntil().toString());
        var outcome = commandService.create(tenantId, terminalId, idempotencyKey,
                new CreateDeviceCommandDTO("ACCESS_SIGNING_KEY_ROTATION", null, request.expiresAt(), payload),
                callerClientId());
        AccessSigningKeyRotationCommandVO command = new AccessSigningKeyRotationCommandVO(
                outcome.command().commandId(), tenantId, terminalId, outcome.command().commandVersion(),
                outcome.command().status(), null, null, outcome.command().expiresAt(), outcome.command().updatedAt());
        return ResponseEntity.status(outcome.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(Result.success(command));
    }

    @GetMapping("/{commandId}")
    public Result<AccessSigningKeyRotationCommandVO> getStatus(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable UUID commandId) {
        return Result.success(commandService.getSigningKeyRotationStatus(tenantId, terminalId, commandId));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String clientId = jwtAuthentication.getToken().getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "Signing key rotation caller identity is missing");
    }
}
