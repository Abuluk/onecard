package com.onecard.notification.controller;

import com.onecard.common.result.Result;
import com.onecard.notification.service.NotificationQueryService;
import com.onecard.notification.service.NotificationReplayService;
import com.onecard.notification.vo.NotificationDeadLetterVO;
import com.onecard.notification.vo.NotificationResultVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import com.onecard.notification.dto.NotificationReplayDTO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@Validated
@Tag(
        name = "通知结果与重试",
        description = "供授权管理和业务服务查询异步通知投递结果。通知失败不会回滚已完成的交易或资金操作。死信重放前应确认供应商、模板及收件人配置已恢复。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/notifications/internal/v1")
@ConditionalOnProperty(name = "onecard.notification.api.enabled", havingValue = "true")
public class NotificationController {
    private final NotificationQueryService query;
    private final NotificationReplayService replay;

    public NotificationController(NotificationQueryService query, NotificationReplayService replay) {
        this.query = query;
        this.replay = replay;
    }

    @GetMapping("/notifications/{notificationId}")
    @Operation(
            summary = "查询单条通知结果",
            description = "用途：查看一条通知的投递渠道、状态和失败信息。使用：传入通知 ID；查询权限需要 onecard.notification.query scope。")
    public Result<NotificationResultVO> get(@PathVariable UUID notificationId) {
        try {
            return Result.success(query.get(notificationId));
        } catch (com.onecard.common.exception.BizException exception) {
            if ("NOT_FOUND".equals(exception.getCode())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            throw exception;
        }
    }

    @GetMapping("/notifications")
    @Operation(
            summary = "按来源事件查询通知",
            description = "用途：查看某业务事件触发的全部通知结果。使用：传入事件标识 eventId，适合交易完成后核查异步通知；需要 onecard.notification.query scope。")
    public Result<List<NotificationResultVO>> byEvent(
            @RequestParam @NotBlank @Size(max = 128) String eventId) {
        return Result.success(query.findByEvent(eventId));
    }

    @GetMapping("/dead-letters")
    @Operation(
            summary = "查询通知死信",
            description = "用途：列出超过自动重试次数、等待人工处理的通知。使用：检查供应商和模板故障后再调用重放接口；需要 onecard.notification.manage scope。")
    public Result<List<NotificationDeadLetterVO>> deadLetters() {
        return Result.success(replay.listDeadLetters());
    }

    @PostMapping("/notifications/{notificationId}/replays")
    @Operation(
            summary = "重试失败通知",
            description = "用途：将失败通知重新加入投递流程。使用：传入 notificationId 和 NotificationReplayDTO 中的幂等标识及重试原因。重放不会改变原交易状态；需要 onecard.notification.replay scope。")
    public Result<String> replay(@PathVariable UUID notificationId, @Valid @RequestBody NotificationReplayDTO request) {
        return Result.success(replay.replay(notificationId, request));
    }
}
