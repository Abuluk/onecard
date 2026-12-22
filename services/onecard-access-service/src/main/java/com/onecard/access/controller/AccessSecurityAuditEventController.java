package com.onecard.access.controller;

import com.onecard.access.dto.AccessAuditEventQuery;
import com.onecard.access.service.AccessSecurityAuditEventService;
import com.onecard.access.vo.AccessSecurityAuditPageVO;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "门禁安全审计查询",
        description = "按租户查询门禁安全与权限变更审计事件。该查询只读，适用于授权审计人员追踪人员、策略、快照和设备安全相关事件。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/access/audit/v1/tenants/{tenantId}/events")
@ConditionalOnProperty(name = "onecard.access.audit.query.enabled", havingValue = "true")
@Validated
public class AccessSecurityAuditEventController {

    private final AccessSecurityAuditEventService service;

    public AccessSecurityAuditEventController(AccessSecurityAuditEventService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(
            summary = "检索门禁安全审计事件",
            description = "用途：按时间、事件类型或关联对象筛选门禁审计记录。使用：传入 tenantId 和 AccessAuditEventQuery 查询条件，按分页参数读取结果。")
    public Result<AccessSecurityAuditPageVO> search(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @ParameterObject @ModelAttribute AccessAuditEventQuery query) {
        return Result.success(service.search(tenantId, query));
    }
}
