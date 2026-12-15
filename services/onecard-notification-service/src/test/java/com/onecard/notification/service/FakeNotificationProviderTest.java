package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.notification.api.dto.NotificationChannel;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FakeNotificationProviderTest {
    @Test
    void exposesStableLowCardinalityOutcomesWithoutRawProviderPayload() {
        NotificationProvider provider = new FakeNotificationProvider(NotificationChannel.SMS,
                FakeNotificationProvider.Outcome.RATE_LIMITED);

        NotificationProviderResult result = provider.send(new NotificationProviderRequest(UUID.randomUUID(),
                "opaque-recipient", NotificationChannel.SMS, "body", "request-digest"));

        assertThat(result.outcome()).isEqualTo(NotificationProviderResult.Outcome.RATE_LIMITED);
        assertThat(result.providerOutcome()).isEqualTo("RATE_LIMITED");
        assertThat(result.failureCode()).isEqualTo("PROVIDER_RATE_LIMIT");
        assertThat(result.responseDigest()).isNull();
    }
}
