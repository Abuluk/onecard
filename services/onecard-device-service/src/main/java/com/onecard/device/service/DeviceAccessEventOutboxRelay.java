package com.onecard.device.service;

import com.onecard.access.api.AccessDeviceEventApi;
import com.onecard.access.api.AccessDeviceEventRequestSignature;
import com.onecard.access.api.dto.DeviceAccessEventReceiptVO;
import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceOutboxMapper.Pending;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;

@Service
@ConditionalOnProperty(name = "onecard.device.access-event-ingestion.enabled", havingValue = "true")
public class DeviceAccessEventOutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceAccessEventOutboxRelay.class);
    private static final int CLAIM_SECONDS = 60;
    private static final int[] RETRY_SECONDS = {1, 2, 5, 10, 30};

    private final DeviceOutboxMapper mapper;
    private final AccessDeviceEventApi accessApi;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final int batchSize;
    private final int manualReviewAfter;
    private final String sharedSecret;

    public DeviceAccessEventOutboxRelay(DeviceOutboxMapper mapper, AccessDeviceEventApi accessApi,
            JsonMapper jsonMapper, Clock clock,
            @Value("${onecard.device.access-event-ingestion.batch-size:25}") int batchSize,
            @Value("${onecard.device.access-event-ingestion.manual-review-after:20}") int manualReviewAfter,
            @Value("${onecard.device.access-event-ingestion.shared-secret:}") String sharedSecret) {
        if (batchSize < 1 || batchSize > 500 || manualReviewAfter < 1) {
            throw new IllegalArgumentException("Access device event outbox settings are invalid");
        }
        if (sharedSecret == null || sharedSecret.isBlank()) {
            throw new IllegalArgumentException("Access device event shared secret is required");
        }
        this.mapper = mapper;
        this.accessApi = accessApi;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.batchSize = batchSize;
        this.manualReviewAfter = manualReviewAfter;
        this.sharedSecret = sharedSecret;
    }

    @Scheduled(fixedDelayString = "${onecard.device.access-event-ingestion.poll-delay-ms:250}")
    public void forwardPendingAccessEvents() {
        Instant now = clock.instant();
        for (Pending pending : mapper.pendingAccess(batchSize, now)) {
            if (!mapper.claim(pending, now, CLAIM_SECONDS)) continue;
            try {
                DeviceEventDTO event = jsonMapper.readValue(pending.event().payloadJson(), DeviceEventDTO.class);
                String path = "/api/access/internal/v1/tenants/" + event.tenantId() + "/device-events";
                String timestamp = Long.toString(clock.instant().getEpochSecond());
                String bodyDigest = AccessDeviceEventRequestSignature.bodyDigest(event);
                String signature = AccessDeviceEventRequestSignature.sign(sharedSecret, timestamp, "POST", path,
                        bodyDigest);
                Result<DeviceAccessEventReceiptVO> receipt = accessApi.ingestDeviceAccessEvent(event.tenantId(),
                        timestamp, bodyDigest, signature, event);
                if (receipt == null || !"SUCCESS".equals(receipt.code()) || receipt.data() == null
                        || !event.messageId().equals(receipt.data().messageId())) {
                    throw new IllegalStateException("Access service did not confirm the device event");
                }
                if (!mapper.published(pending, clock.instant())) {
                    LOGGER.warn("Access device event publish acknowledgement lost eventId={}",
                            pending.event().eventId());
                }
            } catch (Exception exception) {
                retry(pending, exception);
            }
        }
    }

    private void retry(Pending pending, Exception exception) {
        int attempts = pending.attempts() + 1;
        boolean manualReview = attempts >= manualReviewAfter;
        int retrySeconds = RETRY_SECONDS[Math.min(attempts - 1, RETRY_SECONDS.length - 1)];
        if (mapper.failed(pending, clock.instant(), retrySeconds,
                manualReview ? "MANUAL_REVIEW" : "PENDING", exception.getClass().getSimpleName())) {
            if (manualReview) {
                LOGGER.error("Access device event requires manual review eventId={} attempts={} errorType={}",
                        pending.event().eventId(), attempts, exception.getClass().getSimpleName());
            } else {
                LOGGER.warn("Access device event publish failed eventId={} attempts={} retryAfterSeconds={} errorType={}",
                        pending.event().eventId(), attempts, retrySeconds, exception.getClass().getSimpleName());
            }
        } else {
            LOGGER.warn("Access device event failure state update lost eventId={}", pending.event().eventId());
        }
    }
}
