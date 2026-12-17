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
@Tag(
        name = "通知偏好",
        description = "管理接收人对不同事件类型的通知偏好。偏好只影响通知投递，不影响账户、交易或支付状态。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/notifications/v1/preferences")
@ConditionalOnProperty(name = "onecard.notification.api.enabled", havingValue = "true")
public class NotificationPreferenceController {
    private final NotificationPreferenceService service;

    public NotificationPreferenceController(NotificationPreferenceService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(
            summary = "查询通知偏好",
            description = "用途：读取租户、接收人及事件类型对应的通知设置。使用：在查询条件中提供 tenantId、recipientRef 和可选 eventType；需要 onecard.notification.query scope。")
    public Result<List<NotificationPreferenceVO>> list(@Valid NotificationPreferenceQuery request) {
        return Result.success(service.list(request.tenantId(), request.recipientRef(), request.eventType()));
    }

    @PutMapping
    @Operation(
            summary = "更新通知偏好",
            description = "用途：启用或关闭某接收人的特定通知类型。使用：提交 NotificationPreferenceDTO，按响应核对保存结果；需要 onecard.notification.manage scope。")
    public Result<NotificationPreferenceVO> update(@Valid @RequestBody NotificationPreferenceDTO request) {
        return Result.success(service.update(request));
    }
}
