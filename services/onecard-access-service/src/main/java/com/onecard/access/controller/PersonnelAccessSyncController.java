package com.onecard.access.controller;

import com.onecard.access.api.dto.PersonnelAccessSyncBatchDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncBatchVO;
import com.onecard.access.service.PersonnelAccessIngestionService;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "人员门禁数据同步",
        description = "接收权威人员主数据源发来的人员变化批次。接口按租户处理事件标识和版本，用于维护门禁服务人员视图，不由门禁服务创建人员主档。")
@RequestMapping("/api/access/internal/v1/tenants/{tenantId}/personnel-events")
@ConditionalOnProperty(name = "onecard.access.personnel-sync.enabled", havingValue = "true")
@Validated
public class PersonnelAccessSyncController {

    private final PersonnelAccessIngestionService ingestionService;

    public PersonnelAccessSyncController(PersonnelAccessIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping
    @Operation(
            summary = "同步人员变更批次",
            description = "用途：将人员新增、变更或撤销事件同步到门禁服务。使用：由授权人员主数据服务提交 PersonnelAccessSyncBatchDTO，事件 ID 和版本应稳定，以便识别重复或过期事件。")
    public ResponseEntity<Result<PersonnelAccessSyncBatchVO>> synchronize(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @RequestBody PersonnelAccessSyncBatchDTO request) {
        PersonnelAccessSyncBatchVO result = ingestionService.synchronize(tenantId, request);
        return ResponseEntity.ok(Result.success(result));
    }
}
