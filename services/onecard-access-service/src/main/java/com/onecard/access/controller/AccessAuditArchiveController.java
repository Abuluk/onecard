package com.onecard.access.controller;

import com.onecard.access.dto.AccessAuditArchiveCreateDTO;
import com.onecard.access.service.AccessAuditArchiveService;
import com.onecard.access.vo.AccessAuditArchiveRestorationVO;
import com.onecard.access.vo.AccessAuditArchivePageVO;
import com.onecard.access.vo.AccessAuditArchiveVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

@RestController
@RequestMapping("/api/access/management/v1/tenants/{tenantId}/audit-archives")
@Validated
public class AccessAuditArchiveController {

    private final AccessAuditArchiveService service;
    private final JsonMapper jsonMapper;

    public AccessAuditArchiveController(AccessAuditArchiveService service, JsonMapper jsonMapper) {
        this.service = service;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping
    public ResponseEntity<Result<AccessAuditArchiveVO>> archive(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @RequestBody AccessAuditArchiveCreateDTO request) {
        var archive = service.archiveRange(tenantId, request.rangeStart(), request.rangeEnd(), actorId());
        return ResponseEntity.ok(Result.success(AccessAuditArchiveVO.from(archive)));
    }

    @GetMapping
    public Result<AccessAuditArchivePageVO> list(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return Result.success(AccessAuditArchivePageVO.from(service.search(tenantId, page, size)));
    }

    @GetMapping("/{archiveId}")
    public Result<AccessAuditArchiveVO> get(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable UUID archiveId) {
        var archive = service.find(tenantId, archiveId);
        return Result.success(AccessAuditArchiveVO.from(archive));
    }

    @GetMapping("/{archiveId}/restoration")
    public Result<AccessAuditArchiveRestorationVO> restore(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable UUID archiveId) {
        return Result.success(AccessAuditArchiveRestorationVO.from(service.restore(tenantId, archiveId), jsonMapper));
    }

    private static String actorId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String caller = jwtAuthentication.getToken().getClaimAsString("azp");
            if (caller != null && !caller.isBlank()) return caller;
        }
        throw new BizException("ACCESS_DENIED", "Audit archive caller identity is missing");
    }
}
