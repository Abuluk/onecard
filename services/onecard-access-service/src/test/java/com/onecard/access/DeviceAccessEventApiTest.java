package com.onecard.access;

import com.onecard.access.api.AccessDeviceEventRequestSignature;
import com.onecard.access.service.DeviceEventInboxService;
import com.onecard.device.api.dto.DeviceEventType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "onecard.access.device-event-ingestion.enabled=true",
        "onecard.access.device-event-ingestion.shared-secret=test-shared-secret",
        "onecard.security.issuer-uri=http://issuer.test/realms/access-test",
        "onecard.security.audience=onecard-access-service",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceAccessEventApiTest {

    private static final String MESSAGE_ID = "d2ec7d7e-4454-423c-9df2-fb4de33b9bf9";
    private static final String EVENT_BODY = "{\"tenantId\":\"default\",\"terminalId\":\"sim-access-controller-01\","
            + "\"messageId\":\"" + MESSAGE_ID + "\",\"schemaVersion\":1,\"localSeqNo\":1,"
            + "\"payloadDigest\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
            + "\"issuedAt\":\"2026-12-22T07:00:00Z\",\"occurredAt\":\"2026-12-22T07:00:00Z\","
            + "\"eventType\":\"ACCESS\",\"payload\":{}}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeviceEventInboxService inboxService;

    @Test
    void ingestRequiresAValidRecentInternalRequestSignature() throws Exception {
        String path = "/api/access/internal/v1/tenants/default/device-events";
        String digest = AccessDeviceEventRequestSignature.bodyDigest(EVENT_BODY.getBytes(StandardCharsets.UTF_8));
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String validSignature = AccessDeviceEventRequestSignature.sign("test-shared-secret", timestamp, "POST",
                path, digest);
        String invalidSignature = AccessDeviceEventRequestSignature.sign("wrong-secret", timestamp, "POST",
                path, digest);
        when(inboxService.acceptForTenant(eq("default"), org.mockito.ArgumentMatchers.any(),
                eq(DeviceEventType.ACCESS), eq(digest)))
                .thenReturn(DeviceEventInboxService.Receipt.ACCEPTED);

        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(EVENT_BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(path)
                        .header("X-OneCard-Access-Event-Timestamp", timestamp)
                        .header("X-OneCard-Access-Event-Digest", digest)
                        .header("X-OneCard-Access-Event-Signature", invalidSignature)
                        .contentType(MediaType.APPLICATION_JSON).content(EVENT_BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(path)
                        .header("X-OneCard-Access-Event-Timestamp", timestamp)
                        .header("X-OneCard-Access-Event-Digest", digest)
                        .header("X-OneCard-Access-Event-Signature", validSignature)
                        .contentType(MediaType.APPLICATION_JSON).content(EVENT_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messageId").value(MESSAGE_ID))
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));

        verify(inboxService).acceptForTenant(eq("default"), org.mockito.ArgumentMatchers.any(),
                eq(DeviceEventType.ACCESS), eq(digest));
    }
}
