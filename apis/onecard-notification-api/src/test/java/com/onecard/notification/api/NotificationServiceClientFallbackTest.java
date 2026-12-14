package com.onecard.notification.api;

import static org.assertj.core.api.Assertions.assertThat;

import feign.FeignException;
import feign.Request;
import feign.Response;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationServiceClientFallbackTest {
    @Test
    void mapsUnavailableDependencyToStableFailure() {
        NotificationServiceClient client = new NotificationServiceClientFallbackFactory()
                .create(new IllegalStateException("downstream unavailable"));

        var result = client.getResult(UUID.randomUUID());

        assertThat(result.code()).isEqualTo("NOTIFICATION_UNAVAILABLE");
        assertThat(result.data()).isNull();
    }

    @Test
    void preservesNotFoundAsNonRetryableResult() {
        Request request = Request.create(Request.HttpMethod.GET, "/notifications/1", Collections.emptyMap(),
                "".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        FeignException notFound = FeignException.errorStatus("GET /notifications/1", Response.builder()
                .status(404).reason("Not Found").request(request).headers(Collections.emptyMap()).build());
        NotificationServiceClient client = new NotificationServiceClientFallbackFactory().create(notFound);

        assertThat(client.getResult(UUID.randomUUID()).code()).isEqualTo("NOT_FOUND");
    }
}
