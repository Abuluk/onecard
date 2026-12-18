package com.onecard.notification.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.notification.dto.NotificationSelfPreferenceDTO;
import com.onecard.notification.service.NotificationPreferenceService;
import com.onecard.notification.vo.NotificationSelfPreferenceVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "我的通知偏好", description = "持卡人读取和更新与其登录账户绑定的通知偏好。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/notifications/v1/me/preferences")
@ConditionalOnProperty(name = "onecard.notification.api.enabled", havingValue = "true")
public class NotificationSelfPreferenceController {
    private final NotificationPreferenceService preferences;
    private final String tenantId;

    public NotificationSelfPreferenceController(
            NotificationPreferenceService preferences,
            @Value("${NOTIFICATION_EVENT_TENANT_ID:default}") String tenantId) {
        this.preferences = preferences;
        this.tenantId = tenantId;
    }

    @GetMapping
    @Operation(
            summary = "查询我的通知偏好",
            description = "接收人从已验证 Access Token 的 sub 获取，租户由服务端配置。")
    public Result<List<NotificationSelfPreferenceVO>> list(JwtAuthenticationToken authentication) {
        String recipientRef = recipientRef(authentication);
        return Result.success(preferences.listForRecipient(tenantId, recipientRef).stream()
                .map(value -> new NotificationSelfPreferenceVO(value.eventType(), value.channel(), value.enabled()))
                .toList());
    }

    @PutMapping
    @Operation(
            summary = "更新我的通知偏好",
            description = "接收人和操作者从已验证 Access Token 的 sub 获取，客户端不能指定其他接收人。")
    public Result<NotificationSelfPreferenceVO> update(
            @RequestBody @jakarta.validation.Valid NotificationSelfPreferenceDTO request,
            JwtAuthenticationToken authentication) {
        String recipientRef = recipientRef(authentication);
        String actorRef = "user:" + recipientRef;
        var saved = preferences.setEnabled(
                tenantId, recipientRef, request.eventType(), request.channel(), request.enabled(), actorRef);
        return Result.success(new NotificationSelfPreferenceVO(saved.eventType(), saved.channel(), saved.enabled()));
    }

    private static String recipientRef(JwtAuthenticationToken authentication) {
        String subject = authentication.getToken().getSubject();
        try {
            return java.util.UUID.fromString(subject).toString();
        } catch (IllegalArgumentException exception) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }
}
