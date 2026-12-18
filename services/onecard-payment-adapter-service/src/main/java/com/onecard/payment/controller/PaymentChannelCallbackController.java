package com.onecard.payment.controller;

import com.onecard.payment.service.PaymentCallbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.onecard.common.exception.BizException;
import org.springframework.http.MediaType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController
@Tag(
        name = "支付渠道回调",
        description = "由支付渠道服务器调用的支付结果通知入口。请求签名、时间戳、nonce 和原始报文会参与校验。该入口受 onecard.payment.callback.enabled 配置控制，不能由浏览器或普通客户端直接模拟成功通知。")
@RequestMapping("/api/payment-adapter/channel/v1/{channelId}/callbacks")
@ConditionalOnProperty(name = "onecard.payment.callback.enabled", havingValue = "true")
public class PaymentChannelCallbackController {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentChannelCallbackController.class);
    private final PaymentCallbackService callbacks;

    public PaymentChannelCallbackController(PaymentCallbackService callbacks) { this.callbacks = callbacks; }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "接收签名 JSON 支付回调",
            description = "用途：接收支持 JSON 回调格式的支付渠道交易结果。使用：渠道按约定提交原始 JSON，并携带 X-Channel-Timestamp、X-Channel-Nonce、X-Channel-Signature。服务端验证签名和重放后处理事件，成功返回 HTTP 204。")
    public ResponseEntity<Void> receive(@PathVariable String channelId,
            @RequestHeader("X-Channel-Timestamp") String timestamp,
            @RequestHeader("X-Channel-Nonce") String nonce,
            @RequestHeader("X-Channel-Signature") String signature,
            @RequestBody String rawBody) {
        callbacks.accept(channelId, "/api/payment-adapter/channel/v1/" + channelId + "/callbacks",
                timestamp, nonce, signature, rawBody);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    @Operation(
            summary = "接收支付宝表单回调",
            description = "用途：接收支付宝 form-urlencoded 异步通知。使用：由支付宝按商户配置回调该地址，服务端读取原始表单并验签，成功响应纯文本 success。此接口不能用于主动查询支付结果。")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.OK)
    public ResponseEntity<String> receiveAlipay(@PathVariable String channelId, HttpServletRequest request)
            throws IOException {
        String rawBody = org.springframework.util.StreamUtils.copyToString(request.getInputStream(),
                StandardCharsets.UTF_8);
        try {
            callbacks.acceptAlipay(channelId, "/api/payment-adapter/channel/v1/" + channelId + "/callbacks", rawBody);
        } catch (BizException rejection) {
            LOG.warn("payment_callback_rejected channelId={} errorCode={}", channelId, rejection.getCode());
            throw rejection;
        }
        return ResponseEntity.ok("success");
    }
}
