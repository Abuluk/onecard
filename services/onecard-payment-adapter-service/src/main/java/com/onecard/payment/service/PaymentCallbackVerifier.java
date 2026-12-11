package com.onecard.payment.service;

import com.onecard.payment.api.dto.ChannelCallbackDTO;
import com.onecard.payment.config.PaymentChannelProfile;
import java.util.Map;

public interface PaymentCallbackVerifier {
    boolean supports(PaymentChannelProfile profile);

    ChannelCallbackDTO verifyAndNormalize(PaymentChannelProfile profile, String timestamp, String nonce,
            String signature, String rawBody);

    default ChannelCallbackDTO verifyAndNormalize(PaymentChannelProfile profile, Map<String, String> parameters,
            String rawBody) {
        throw new UnsupportedOperationException("This callback verifier does not accept form notifications");
    }
}
