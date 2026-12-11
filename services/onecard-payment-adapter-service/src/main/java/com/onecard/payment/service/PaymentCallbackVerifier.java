package com.onecard.payment.service;

import com.onecard.payment.api.dto.ChannelCallbackDTO;
import com.onecard.payment.config.PaymentChannelProfile;

public interface PaymentCallbackVerifier {
    boolean supports(PaymentChannelProfile profile);

    ChannelCallbackDTO verifyAndNormalize(PaymentChannelProfile profile, String timestamp, String nonce,
            String signature, String rawBody);
}
