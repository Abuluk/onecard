package com.onecard.access.controller;

import com.onecard.access.dto.AccessAuditArchiveCreateDTO;
import com.onecard.access.service.AccessAuditArchiveService;
import com.onecard.access.vo.AccessAuditArchiveRestorationVO;
import com.onecard.access.vo.AccessAuditArchivePageVO;
import com.onecard.access.vo.AccessAuditArchiveVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(
        name = "门禁审计归档",
        description = "门禁审计数据归档和查询接口。管理员按租户和时间范围创建归档，之后可以分页查询归档元数据或读取归档还原内容。")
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
    @Operation(
            summary = "创建门禁审计归档",
            description = "用途：将指定时间范围内的门禁审计记录归档。使用：传入 tenantId 和 AccessAuditArchiveCreateDTO 中的起止时间，归档创建完成后保存 archiveId。")
    public ResponseEntity<Result<AccessAuditArchiveVO>> archive(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @RequestBody AccessAuditArchiveCreateDTO request) {
        var archive = service.archiveRange(tenantId, request.rangeStart(), request.rangeEnd(), actorId());
        return ResponseEntity.ok(Result.success(AccessAuditArchiveVO.from(archive)));
    }

    @GetMapping
    @Operation(
            summary = "分页查询审计归档",
            description = "用途：按租户查询已创建的审计归档批次。使用：通过 page 和 size 翻页，size 最大为 100。")
    public Result<AccessAuditArchivePageVO> list(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return Result.success(AccessAuditArchivePageVO.from(service.search(tenantId, page, size)));
    }

    @GetMapping("/{archiveId}")
    @Operation(
            summary = "查询审计归档信息",
            description = "用途：读取指定归档批次的时间范围、对象及归档状态。使用：传入创建归档时返回的 archiveId。")
    public Result<AccessAuditArchiveVO> get(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @PathVariable UUID archiveId) {
        var archive = service.find(tenantId, archiveId);
        return Result.success(AccessAuditArchiveVO.from(archive));
    }

    @GetMapping("/{archiveId}/restoration")
    @Operation(
            summary = "读取审计归档内容",
            description = "用途：还原并读取指定归档中的审计数据。使用：传入 tenantId 和 archiveId，返回归档内容及其校验信息。")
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
