package com.onecard.payment.controller;

import com.onecard.payment.service.PaymentCallbackService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payment-adapter/channel/v1/{channelId}/callbacks")
@ConditionalOnProperty(name = "onecard.payment.callback.enabled", havingValue = "true")
public class PaymentChannelCallbackController {
    private final PaymentCallbackService callbacks;

    public PaymentChannelCallbackController(PaymentCallbackService callbacks) { this.callbacks = callbacks; }

    @PostMapping
    public ResponseEntity<Void> receive(@PathVariable String channelId,
            @RequestHeader("X-Channel-Timestamp") String timestamp,
            @RequestHeader("X-Channel-Nonce") String nonce,
            @RequestHeader("X-Channel-Signature") String signature,
            @RequestBody String rawBody) {
        callbacks.accept(channelId, "/api/payment-adapter/channel/v1/" + channelId + "/callbacks",
                timestamp, nonce, signature, rawBody);
        return ResponseEntity.noContent().build();
    }
}
