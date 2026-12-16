package com.onecard.notification.controller;

import com.onecard.common.result.Result;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.dto.NotificationPreferenceDTO;
import com.onecard.notification.dto.NotificationPreferenceQuery;
import com.onecard.notification.service.NotificationPreferenceService;
import com.onecard.notification.vo.NotificationPreferenceVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "Notification preferences")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/notifications/v1/preferences")
@ConditionalOnProperty(name = "onecard.notification.api.enabled", havingValue = "true")
public class NotificationPreferenceController {
    private final NotificationPreferenceService service;

    public NotificationPreferenceController(NotificationPreferenceService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Query notification preferences",
            description = "Requires the onecard.notification.query scope.")
    public Result<List<NotificationPreferenceVO>> list(@Valid NotificationPreferenceQuery request) {
        return Result.success(service.list(request.tenantId(), request.recipientRef(), request.eventType()));
    }

    @PutMapping
    @Operation(summary = "Update one notification preference",
            description = "Requires the onecard.notification.manage scope.")
    public Result<NotificationPreferenceVO> update(@Valid @RequestBody NotificationPreferenceDTO request) {
        return Result.success(service.update(request));
    }
}
