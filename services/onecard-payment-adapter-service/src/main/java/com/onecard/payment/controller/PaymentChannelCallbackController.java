package com.onecard.payment.controller;

import com.onecard.payment.service.PaymentCallbackService;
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
@RequestMapping("/api/payment-adapter/channel/v1/{channelId}/callbacks")
@ConditionalOnProperty(name = "onecard.payment.callback.enabled", havingValue = "true")
public class PaymentChannelCallbackController {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentChannelCallbackController.class);
    private final PaymentCallbackService callbacks;

    public PaymentChannelCallbackController(PaymentCallbackService callbacks) { this.callbacks = callbacks; }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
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
