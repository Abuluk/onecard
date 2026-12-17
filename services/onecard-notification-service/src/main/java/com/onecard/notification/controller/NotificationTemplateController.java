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
@Tag(
        name = "通知模板",
        description = "通知管理员使用的模板草稿、版本发布与停用接口。先创建草稿并检查变量，再按模板编码、版本、渠道和语言发布。模板变更不会重写已经完成的通知记录。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/notifications/internal/v1/templates")
@ConditionalOnProperty(name = "onecard.notification.api.enabled", havingValue = "true")
public class NotificationTemplateController {
    private final NotificationTemplateService service;

    public NotificationTemplateController(NotificationTemplateService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(
            summary = "创建通知模板草稿",
            description = "用途：创建指定模板编码、渠道和语言的待发布版本。使用：提交 NotificationTemplateDTO，检查模板内容与变量后再调用发布接口；需要 onecard.notification.manage scope。")
    public Result<NotificationTemplateVO> create(@Valid @RequestBody NotificationTemplateDTO request) {
        return Result.success(service.create(request));
    }

    @GetMapping
    @Operation(
            summary = "查询通知模板版本",
            description = "用途：列出指定 templateCode 的模板版本和状态。使用：先查询可用版本，再决定发布或停用；需要 onecard.notification.manage scope。")
    public Result<List<NotificationTemplateVO>> list(@RequestParam String templateCode) {
        return Result.success(service.list(templateCode));
    }

    @PostMapping("/{templateCode}/{version}/{channel}/{locale}/publish")
    @Operation(
            summary = "发布通知模板",
            description = "用途：使指定模板版本在对应渠道和语言下可用于后续通知。使用：传入 templateCode、version、channel、locale 和 actorRef；发布前应先创建并核对草稿，需要 onecard.notification.manage scope。")
    public Result<NotificationTemplateVO> publish(@PathVariable String templateCode, @PathVariable int version,
            @PathVariable NotificationChannel channel, @PathVariable String locale, @RequestParam String actorRef) {
        return Result.success(service.publish(templateCode, version, channel, locale, actorRef));
    }

    @PostMapping("/{templateCode}/{version}/{channel}/{locale}/disable")
    @Operation(
            summary = "停用通知模板",
            description = "用途：停止指定模板版本用于新通知。使用：传入模板编码、版本、渠道、语言及 actorRef；已有投递记录不受影响，需要 onecard.notification.manage scope。")
    public Result<NotificationTemplateVO> disable(@PathVariable String templateCode, @PathVariable int version,
            @PathVariable NotificationChannel channel, @PathVariable String locale, @RequestParam String actorRef) {
        return Result.success(service.deactivate(templateCode, version, channel, locale, actorRef));
    }
}
