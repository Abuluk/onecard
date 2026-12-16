package com.onecard.notification.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.notification.api.dto.NotificationChannel;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationProviderPropertiesTest {
    @Test
    void resolvesIndependentChannelProfilesAndTimeouts() {
        NotificationProviderProperties properties = new NotificationProviderProperties();
        NotificationProviderProperties.ChannelProfileProperties sms =
                new NotificationProviderProperties.ChannelProfileProperties();
        sms.setProfile("sms-sandbox");
        sms.setProvider("alipay-sms");
        sms.setEnabled(false);
        sms.setMaxConcurrentRequests(2);
        sms.setMaxRequestsPerSecond(10);
        sms.setConnectTimeoutMs(250);
        sms.setReadTimeoutMs(1500);
        sms.setFakeOutcome("RATE_LIMITED");
        properties.setChannels(Map.of("sms", sms));

        var smsProfile = properties.profiles().get(NotificationChannel.SMS);
        var pushProfile = properties.profiles().get(NotificationChannel.PUSH);

        assertThat(smsProfile.name()).isEqualTo("sms-sandbox");
        assertThat(smsProfile.provider()).isEqualTo("alipay-sms");
        assertThat(smsProfile.enabled()).isFalse();
        assertThat(smsProfile.maxConcurrentRequests()).isEqualTo(2);
        assertThat(smsProfile.maxRequestsPerSecond()).isEqualTo(10);
        assertThat(smsProfile.connectTimeout().toMillis()).isEqualTo(250);
        assertThat(smsProfile.readTimeout().toMillis()).isEqualTo(1500);
        assertThat(properties.channel(NotificationChannel.SMS).getFakeOutcome()).isEqualTo("RATE_LIMITED");
        assertThat(pushProfile.name()).isEqualTo("fake");
        assertThat(pushProfile.provider()).isEqualTo("fake");
    }
}
