package com.onecard.access.controller;

import com.onecard.access.api.dto.DeviceAccessEventReceiptVO;
import com.onecard.access.service.DeviceEventInboxService;
import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "设备门禁事件接收", description = "接收设备服务 outbox 转发的门禁控制器事件并幂等写入审计。")
@RequestMapping("/api/access/internal/v1/tenants/{tenantId}/device-events")
@ConditionalOnProperty(name = "onecard.access.device-event-ingestion.enabled", havingValue = "true")
@Validated
public class DeviceAccessEventController {

    private final DeviceEventInboxService inboxService;

    public DeviceAccessEventController(DeviceEventInboxService inboxService) {
        this.inboxService = inboxService;
    }

    @PostMapping
    @Operation(summary = "接收门禁设备事件", description = "由设备服务 outbox relay 调用。服务端验证 HMAC-SHA256 和租户身份。"
            + "重复投递返回 DUPLICATE，事件按消息 ID 幂等处理。", parameters = {
                    @Parameter(name = "X-OneCard-Access-Event-Timestamp", in = ParameterIn.HEADER, required = true,
                            description = "Unix epoch 秒时间戳，有效偏差不超过 120 秒"),
                    @Parameter(name = "X-OneCard-Access-Event-Signature", in = ParameterIn.HEADER, required = true,
                            description = "按时间戳、HTTP 方法、请求路径和规范化请求体摘要计算的 HMAC-SHA256")
            })
    public ResponseEntity<Result<DeviceAccessEventReceiptVO>> ingest(
            @PathVariable @NotBlank @Size(max = 64)
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String tenantId,
            @RequestHeader("X-OneCard-Access-Event-Digest") String signedBodyDigest,
            @Valid @RequestBody DeviceEventDTO event) {
        DeviceEventInboxService.Receipt receipt = inboxService.acceptForTenant(tenantId, event,
                DeviceEventType.ACCESS, signedBodyDigest);
        return ResponseEntity.ok(Result.success(new DeviceAccessEventReceiptVO(event.messageId(), receipt.name())));
    }
}
