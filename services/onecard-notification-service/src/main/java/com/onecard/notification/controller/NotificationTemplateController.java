package com.onecard.notification.controller;

import com.onecard.common.result.Result;
import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.dto.NotificationTemplateDTO;
import com.onecard.notification.service.NotificationTemplateService;
import com.onecard.notification.vo.NotificationTemplateVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "Notification templates")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/notifications/internal/v1/templates")
@ConditionalOnProperty(name = "onecard.notification.api.enabled", havingValue = "true")
public class NotificationTemplateController {
    private final NotificationTemplateService service;

    public NotificationTemplateController(NotificationTemplateService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Create a notification template draft",
            description = "Requires the onecard.notification.manage scope.")
    public Result<NotificationTemplateVO> create(@Valid @RequestBody NotificationTemplateDTO request) {
        return Result.success(service.create(request));
    }

    @GetMapping
    @Operation(summary = "List notification template versions",
            description = "Requires the onecard.notification.manage scope.")
    public Result<List<NotificationTemplateVO>> list(@RequestParam String templateCode) {
        return Result.success(service.list(templateCode));
    }

    @PostMapping("/{templateCode}/{version}/{channel}/{locale}/publish")
    @Operation(summary = "Publish a notification template",
            description = "Requires the onecard.notification.manage scope.")
    public Result<NotificationTemplateVO> publish(@PathVariable String templateCode, @PathVariable int version,
            @PathVariable NotificationChannel channel, @PathVariable String locale, @RequestParam String actorRef) {
        return Result.success(service.publish(templateCode, version, channel, locale, actorRef));
    }

    @PostMapping("/{templateCode}/{version}/{channel}/{locale}/disable")
    @Operation(summary = "Disable a notification template",
            description = "Requires the onecard.notification.manage scope.")
    public Result<NotificationTemplateVO> disable(@PathVariable String templateCode, @PathVariable int version,
            @PathVariable NotificationChannel channel, @PathVariable String locale, @RequestParam String actorRef) {
        return Result.success(service.deactivate(templateCode, version, channel, locale, actorRef));
    }
}
