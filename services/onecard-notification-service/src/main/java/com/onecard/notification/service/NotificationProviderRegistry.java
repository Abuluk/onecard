package com.onecard.notification.service;

import com.onecard.common.exception.BizException;
import com.onecard.notification.api.dto.NotificationChannel;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class NotificationProviderRegistry {
    private final Map<NotificationChannel, NotificationProvider> providers;

    public NotificationProviderRegistry(List<NotificationProvider> providers) {
        EnumMap<NotificationChannel, NotificationProvider> mapped = new EnumMap<>(NotificationChannel.class);
        providers.forEach(provider -> mapped.put(provider.channel(), provider));
        this.providers = Map.copyOf(mapped);
    }

    public NotificationProvider require(NotificationChannel channel) {
        NotificationProvider provider = providers.get(channel);
        if (provider == null) throw new BizException("PROVIDER_NOT_CONFIGURED", "Notification provider is not configured");
        return provider;
    }
}
