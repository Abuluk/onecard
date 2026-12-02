package com.onecard.device.service;

import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceOutboxMapper.Pending;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

public class DeviceOutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceOutboxRelay.class);
    private static final int CLAIM_SECONDS = 60;
    private static final int[] RETRY_SECONDS = {1, 2, 5, 10, 30};

    private final DeviceOutboxMapper mapper;
    private final DefaultMQProducer producer;
    private final String consumptionTopic;
    private final String accessTopic;
    private final String verificationTopic;
    private final int consumptionBatchSize;
    private final int backgroundBatchSize;
    private final int manualReviewAfter;
    private final Counter publishSuccesses;
    private final Counter publishFailures;
    private final Counter retries;
    private final Counter manualReviews;

    public DeviceOutboxRelay(DeviceOutboxMapper mapper, DefaultMQProducer producer, String consumptionTopic,
            String accessTopic, String verificationTopic, int consumptionBatchSize, int backgroundBatchSize,
            int manualReviewAfter, long consumptionPollDelayMs, long backgroundPollDelayMs,
            MeterRegistry meterRegistry) {
        if (consumptionBatchSize < 1 || consumptionBatchSize > 500 || backgroundBatchSize < 1
                || backgroundBatchSize > 500 || manualReviewAfter < 1 || consumptionPollDelayMs < 10
                || backgroundPollDelayMs < 10) {
            throw new IllegalArgumentException("Device outbox settings are invalid");
        }
        this.mapper = mapper;
        this.producer = producer;
        this.consumptionTopic = consumptionTopic;
        this.accessTopic = accessTopic;
        this.verificationTopic = verificationTopic;
        this.consumptionBatchSize = consumptionBatchSize;
        this.backgroundBatchSize = backgroundBatchSize;
        this.manualReviewAfter = manualReviewAfter;
        this.publishSuccesses = Counter.builder("onecard_device_outbox_publish_successes_total")
                .description("Device outbox events persisted as published").register(meterRegistry);
        this.publishFailures = Counter.builder("onecard_device_outbox_publish_failures_total")
                .description("Device outbox publish attempts that failed").register(meterRegistry);
        this.retries = Counter.builder("onecard_device_outbox_retries_total")
                .description("Device outbox events scheduled for retry").register(meterRegistry);
        this.manualReviews = Counter.builder("onecard_device_outbox_manual_review_total")
                .description("Device outbox events moved to manual review").register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${onecard.device.outbox.poll-delay-ms:100}",
            scheduler = "deviceConsumptionOutboxScheduler")
    public void publishPending() {
        Instant now = Instant.now();
        publish(mapper.pendingConsumption(consumptionBatchSize, now), now);
    }

    @Scheduled(fixedDelayString = "${onecard.device.outbox.background-poll-delay-ms:250}",
            scheduler = "deviceBackgroundOutboxScheduler")
    public void publishBackgroundPending() {
        Instant now = Instant.now();
        publish(mapper.pendingBackground(backgroundBatchSize, now), now);
    }

    private void publish(List<Pending> pending, Instant now) {
        for (Pending item : pending) {
            if (!mapper.claim(item, now, CLAIM_SECONDS)) continue;
            try {
                publish(item.event());
                if (!mapper.published(item, Instant.now())) {
                    LOGGER.warn("Device outbox publish acknowledgement lost eventId={}", item.event().eventId());
                } else {
                    publishSuccesses.increment();
                }
            } catch (Exception exception) {
                publishFailures.increment();
                int attempts = item.attempts() + 1;
                String status = attempts >= manualReviewAfter ? "MANUAL_REVIEW" : "PENDING";
                int delay = retrySeconds(attempts);
                if (!mapper.failed(item, Instant.now(), delay, status, exception.getClass().getSimpleName())) {
                    LOGGER.warn("Device outbox failure state update lost eventId={}", item.event().eventId());
                    continue;
                }
                if ("MANUAL_REVIEW".equals(status)) {
                    manualReviews.increment();
                    LOGGER.error("Device outbox event requires manual review eventId={} attempts={} errorType={}",
                            item.event().eventId(), attempts, exception.getClass().getSimpleName());
                } else {
                    retries.increment();
                    LOGGER.warn("Device outbox publish failed eventId={} attempts={} retryAfterSeconds={} errorType={}",
                            item.event().eventId(), attempts, delay, exception.getClass().getSimpleName());
                }
            }
        }
    }

    private void publish(DeviceOutboxEvent event) throws Exception {
        String topic = switch (event.eventType()) {
            case CONSUMPTION -> consumptionTopic;
            case ACCESS -> accessTopic;
            case VERIFICATION -> verificationTopic;
        };
        Message message = new Message(topic, event.eventType().name(), event.messageId().toString(),
                event.payloadJson().getBytes(StandardCharsets.UTF_8));
        message.setKeys(event.messageId().toString());
        message.putUserProperty("tenantId", event.tenantId());
        message.putUserProperty("terminalId", event.terminalId());
        message.putUserProperty("localSeqNo", Long.toString(event.localSeqNo()));
        message.putUserProperty("schemaVersion", Integer.toString(event.schemaVersion()));
        var result = producer.send(message);
        if (result == null || result.getSendStatus() != SendStatus.SEND_OK) {
            throw new IllegalStateException("RocketMQ did not confirm the device event");
        }
    }

    private static int retrySeconds(int attempts) {
        return attempts <= RETRY_SECONDS.length ? RETRY_SECONDS[attempts - 1] : 60;
    }

}
