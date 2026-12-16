package com.onecard.notification.config;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.service.NotificationProviderProfile;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "onecard.notification.providers")
public class NotificationProviderProperties {
    private Map<String, ChannelProfileProperties> channels = new LinkedHashMap<>();

    public Map<String, ChannelProfileProperties> getChannels() {
        return channels;
    }

    public void setChannels(Map<String, ChannelProfileProperties> channels) {
        this.channels = channels == null ? new LinkedHashMap<>() : new LinkedHashMap<>(channels);
    }

    public ChannelProfileProperties channel(NotificationChannel channel) {
        return channels.getOrDefault(channel.name().toLowerCase(Locale.ROOT), new ChannelProfileProperties());
    }

    public Map<NotificationChannel, NotificationProviderProfile> profiles() {
        Map<NotificationChannel, NotificationProviderProfile> profiles = new LinkedHashMap<>();
        for (NotificationChannel channel : NotificationChannel.values()) {
            ChannelProfileProperties properties = channel(channel);
            profiles.put(channel, new NotificationProviderProfile(properties.getProfile(), properties.getProvider(),
                    properties.isEnabled(),
                    properties.getMaxConcurrentRequests(), properties.getMaxRequestsPerSecond(),
                    Duration.ofMillis(properties.getConnectTimeoutMs()),
                    Duration.ofMillis(properties.getReadTimeoutMs())));
        }
        return Map.copyOf(profiles);
    }

    public static class ChannelProfileProperties {
        private String profile = "fake";
        private String provider = "fake";
        private boolean enabled = true;
        private int maxConcurrentRequests = 8;
        private int maxRequestsPerSecond;
        private long connectTimeoutMs = 1000;
        private long readTimeoutMs = 5000;
        private String fakeOutcome;

        public String getProfile() { return profile; }
        public void setProfile(String profile) { this.profile = profile; }
        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getMaxConcurrentRequests() { return maxConcurrentRequests; }
        public void setMaxConcurrentRequests(int maxConcurrentRequests) { this.maxConcurrentRequests = maxConcurrentRequests; }
        public int getMaxRequestsPerSecond() { return maxRequestsPerSecond; }
        public void setMaxRequestsPerSecond(int maxRequestsPerSecond) { this.maxRequestsPerSecond = maxRequestsPerSecond; }
        public long getConnectTimeoutMs() { return connectTimeoutMs; }
        public void setConnectTimeoutMs(long connectTimeoutMs) { this.connectTimeoutMs = connectTimeoutMs; }
        public long getReadTimeoutMs() { return readTimeoutMs; }
        public void setReadTimeoutMs(long readTimeoutMs) { this.readTimeoutMs = readTimeoutMs; }
        public String getFakeOutcome() { return fakeOutcome; }
        public void setFakeOutcome(String fakeOutcome) { this.fakeOutcome = fakeOutcome; }
    }
}
