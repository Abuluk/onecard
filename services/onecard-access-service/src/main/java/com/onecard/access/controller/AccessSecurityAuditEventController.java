package com.onecard.access.controller;

import com.onecard.access.dto.AccessAuditEventQuery;
import com.onecard.access.service.AccessSecurityAuditEventService;
import com.onecard.access.vo.AccessSecurityAuditPageVO;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/access/audit/v1/tenants/{tenantId}/events")
@ConditionalOnProperty(name = "onecard.access.audit.query.enabled", havingValue = "true")
@Validated
public class AccessSecurityAuditEventController {

    private final AccessSecurityAuditEventService service;

    public AccessSecurityAuditEventController(AccessSecurityAuditEventService service) {
        this.service = service;
    }

    @GetMapping
    public Result<AccessSecurityAuditPageVO> search(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @ModelAttribute AccessAuditEventQuery query) {
        return Result.success(service.search(tenantId, query));
    }
}
