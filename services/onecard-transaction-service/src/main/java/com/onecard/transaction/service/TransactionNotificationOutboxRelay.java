package com.onecard.transaction.service;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.transaction.mapper.TransactionNotificationOutboxMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.springframework.scheduling.annotation.Scheduled;

public class TransactionNotificationOutboxRelay {
    private final TransactionNotificationOutboxMapper mapper;
    private final DefaultMQProducer producer;
    private final String topic;
    private final int batchSize;
    private final int manualReviewAfter;
    private final Clock clock;

    public TransactionNotificationOutboxRelay(TransactionNotificationOutboxMapper mapper, DefaultMQProducer producer,
            String topic, int batchSize, int manualReviewAfter) {
        this(mapper, producer, topic, batchSize, manualReviewAfter, Clock.systemUTC());
    }

    TransactionNotificationOutboxRelay(TransactionNotificationOutboxMapper mapper, DefaultMQProducer producer,
            String topic, int batchSize, int manualReviewAfter, Clock clock) {
        this.mapper = mapper;
        this.producer = producer;
        this.topic = topic;
        this.batchSize = batchSize;
        this.manualReviewAfter = manualReviewAfter;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${onecard.transaction.notification.outbox.poll-delay-ms:100}")
    public void publishPending() {
        Instant now = clock.instant();
        for (TransactionNotificationOutboxMapper.PendingEvent event : mapper.pending(batchSize, now)) {
            if (!mapper.claim(event.eventId(), now, now.plusSeconds(60))) continue;
            try {
                Message message = new Message(topic, "NOTIFICATION_EVENT", event.eventId(),
                        event.eventJson().getBytes(StandardCharsets.UTF_8));
                message.setKeys(event.eventId());
                if (producer.send(message).getSendStatus() != SendStatus.SEND_OK) {
                    throw new IllegalStateException("RocketMQ did not confirm transaction notification event");
                }
                mapper.published(event.eventId(), clock.instant());
            } catch (Exception exception) {
                int attempts = event.attempts() + 1;
                String status = attempts >= manualReviewAfter ? "MANUAL_REVIEW" : "PENDING";
                mapper.failed(event.eventId(), status, retrySeconds(attempts), exception.getClass().getSimpleName(),
                        clock.instant());
            }
        }
    }

    private static int retrySeconds(int attempts) {
        if (attempts <= 5) return new int[] {1, 2, 5, 10, 30}[attempts - 1];
        return ThreadLocalRandom.current().nextInt(30, 61);
    }
}
