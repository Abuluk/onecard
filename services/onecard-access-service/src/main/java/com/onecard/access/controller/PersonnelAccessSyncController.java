package com.onecard.access.controller;

import com.onecard.access.api.dto.PersonnelAccessSyncBatchDTO;
import com.onecard.access.api.dto.PersonnelAccessSyncBatchVO;
import com.onecard.access.service.PersonnelAccessIngestionService;
import com.onecard.common.result.Result;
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
@RequestMapping("/api/access/internal/v1/tenants/{tenantId}/personnel-events")
@ConditionalOnProperty(name = "onecard.access.personnel-sync.enabled", havingValue = "true")
@Validated
public class PersonnelAccessSyncController {

    private final PersonnelAccessIngestionService ingestionService;

    public PersonnelAccessSyncController(PersonnelAccessIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping
    public ResponseEntity<Result<PersonnelAccessSyncBatchVO>> synchronize(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @Valid @RequestBody PersonnelAccessSyncBatchDTO request) {
        PersonnelAccessSyncBatchVO result = ingestionService.synchronize(tenantId, request);
        return ResponseEntity.ok(Result.success(result));
    }
}
