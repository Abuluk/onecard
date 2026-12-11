package com.onecard.payment.config;

import com.onecard.common.exception.BizException;
import com.onecard.payment.service.PaymentProviderAdapter;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class PaymentChannelRegistry {
    private final Map<String, PaymentChannelProfile> profiles;
    private final List<PaymentProviderAdapter> adapters;

    public PaymentChannelRegistry(PaymentChannelProperties properties, List<PaymentProviderAdapter> adapters) {
        this.profiles = properties.profiles();
        this.adapters = List.copyOf(adapters);
    }

    public PaymentChannelProfile require(String channelId) {
        PaymentChannelProfile profile = profiles.get(channelId);
        if (profile == null) throw new BizException("CHANNEL_NOT_FOUND", "Payment channel is not registered");
        return profile;
    }

    public PaymentChannelProfile requireEnabled(String channelId) {
        PaymentChannelProfile profile = require(channelId);
        if (!profile.enabled()) throw new BizException("CHANNEL_DISABLED", "Payment channel is disabled");
        return profile;
    }

    public Map<String, PaymentChannelProfile> profiles() {
        return profiles;
    }

    public PaymentProviderAdapter requireAdapter(PaymentChannelProfile profile) {
        return adapters.stream().filter(adapter -> adapter.supports(profile)).findFirst()
                .orElseThrow(() -> new BizException("CHANNEL_ADAPTER_UNAVAILABLE", "Payment channel adapter is not implemented"));
    }
}
