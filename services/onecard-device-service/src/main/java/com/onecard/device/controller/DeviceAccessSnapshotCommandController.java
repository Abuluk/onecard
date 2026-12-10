package com.onecard.device.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.api.dto.AccessSnapshotCommandCreateDTO;
import com.onecard.device.api.dto.AccessSnapshotCommandVO;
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
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

@RestController
@RequestMapping("/api/device/internal/v1/tenants/{tenantId}/devices/{terminalId}/access-snapshot-commands")
@ConditionalOnProperty(name = {"onecard.device.registry.enabled", "onecard.device.access-snapshot.enabled"},
        havingValue = "true")
@Validated
public class DeviceAccessSnapshotCommandController {

    private final DeviceCommandService commandService;
    private final JsonMapper jsonMapper;

    public DeviceAccessSnapshotCommandController(DeviceCommandService commandService, JsonMapper jsonMapper) {
        this.commandService = commandService;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping
    public ResponseEntity<Result<AccessSnapshotCommandVO>> create(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(min = 8, max = 128)
            @Pattern(regexp = "^[A-Za-z0-9._:-]+$") String idempotencyKey,
            @Valid @RequestBody AccessSnapshotCommandCreateDTO request) {
        ObjectNode commandPayload = jsonMapper.createObjectNode();
        commandPayload.put("snapshotId", request.snapshotId().toString());
        commandPayload.put("scopeRef", request.scopeRef());
        commandPayload.put("snapshotVersion", request.snapshotVersion());
        commandPayload.put("snapshotDigest", request.snapshotDigest());
        commandPayload.set("signedSnapshot", request.signedSnapshot());
        if (request.signedCredentialSnapshot() != null) {
            commandPayload.set("signedCredentialSnapshot", request.signedCredentialSnapshot());
        }
        if (request.signedConsumptionSnapshot() != null) {
            commandPayload.set("signedConsumptionSnapshot", request.signedConsumptionSnapshot());
        }

        var outcome = commandService.create(tenantId, terminalId, idempotencyKey,
                new CreateDeviceCommandDTO("ACCESS_SNAPSHOT_APPLY", null, request.expiresAt(), commandPayload),
                callerClientId());
        AccessSnapshotCommandVO response = new AccessSnapshotCommandVO(outcome.command().commandId(), tenantId,
                terminalId, outcome.command().commandVersion(), outcome.command().status(), null,
                outcome.command().payloadDigest(), null, null, 0, outcome.command().expiresAt(),
                outcome.command().updatedAt());
        return ResponseEntity.status(outcome.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(Result.success(response));
    }

    @GetMapping("/{commandId}")
    public Result<AccessSnapshotCommandVO> getStatus(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable @NotBlank @Size(max = 128)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String terminalId,
            @PathVariable UUID commandId) {
        return Result.success(commandService.getAccessSnapshotStatus(tenantId, terminalId, commandId));
    }

    private static String callerClientId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String clientId = jwtAuthentication.getToken().getClaimAsString("azp");
            if (clientId != null && !clientId.isBlank()) return clientId;
        }
        throw new BizException("ACCESS_DENIED", "Access snapshot command caller identity is missing");
    }
}
