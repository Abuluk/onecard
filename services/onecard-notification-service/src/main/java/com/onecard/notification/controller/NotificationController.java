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
@Tag(name = "Notification results")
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
    @Operation(summary = "Query one notification result", description = "Requires the onecard.notification.query scope.")
    public Result<NotificationResultVO> get(@PathVariable UUID notificationId) {
        try {
            return Result.success(query.get(notificationId));
        } catch (com.onecard.common.exception.BizException exception) {
            if ("NOT_FOUND".equals(exception.getCode())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            throw exception;
        }
    }

    @GetMapping("/notifications")
    @Operation(summary = "Query notification results by source event",
            description = "Requires the onecard.notification.query scope.")
    public Result<List<NotificationResultVO>> byEvent(
            @RequestParam @NotBlank @Size(max = 128) String eventId) {
        return Result.success(query.findByEvent(eventId));
    }

    @GetMapping("/dead-letters")
    @Operation(summary = "List notification dead letters",
            description = "Requires the onecard.notification.manage scope.")
    public Result<List<NotificationDeadLetterVO>> deadLetters() {
        return Result.success(replay.listDeadLetters());
    }

    @PostMapping("/notifications/{notificationId}/replays")
    @Operation(summary = "Replay a failed notification",
            description = "Requires the onecard.notification.replay scope.")
    public Result<String> replay(@PathVariable UUID notificationId, @Valid @RequestBody NotificationReplayDTO request) {
        return Result.success(replay.replay(notificationId, request));
    }
}
