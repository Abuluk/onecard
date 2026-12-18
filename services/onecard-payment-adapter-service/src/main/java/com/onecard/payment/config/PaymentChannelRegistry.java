package com.onecard.payment.config;

import com.onecard.common.exception.BizException;
import com.onecard.payment.service.PaymentProviderAdapter;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class PaymentChannelRegistry {
    private volatile Map<String, PaymentChannelProfile> profiles;
    private final Map<String, PaymentChannelProfile> propertyProfiles;
    private final List<PaymentProviderAdapter> adapters;

    public PaymentChannelRegistry(PaymentChannelProperties properties, List<PaymentProviderAdapter> adapters) {
        this.propertyProfiles = properties.profiles();
        this.profiles = propertyProfiles;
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

    public Set<String> replacePersistedProfiles(Map<String, PaymentChannelProfile> persistedProfiles) {
        Map<String, PaymentChannelProfile> combined = new LinkedHashMap<>(propertyProfiles);
        combined.putAll(persistedProfiles);
        Map<String, PaymentChannelProfile> replacement = Map.copyOf(combined);
        Set<String> changedChannelIds = new HashSet<>();
        Set<String> channelIds = new HashSet<>(profiles.keySet());
        channelIds.addAll(replacement.keySet());
        for (String channelId : channelIds) {
            if (!Objects.equals(profiles.get(channelId), replacement.get(channelId))) {
                changedChannelIds.add(channelId);
            }
        }
        profiles = replacement;
        return Set.copyOf(changedChannelIds);
    }

    public boolean supports(PaymentChannelProfile profile) {
        return adapters.stream().anyMatch(adapter -> adapter.supports(profile));
    }

    public PaymentProviderAdapter requireAdapter(PaymentChannelProfile profile) {
        return adapters.stream().filter(adapter -> adapter.supports(profile)).findFirst()
                .orElseThrow(() -> new BizException("CHANNEL_ADAPTER_UNAVAILABLE", "Payment channel adapter is not implemented"));
    }
}
