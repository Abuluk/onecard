package com.onecard.account.config;

import com.onecard.account.service.AccountEventPublisher;
import com.onecard.account.entity.AccountOutboxEvent;

import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class AccountOutboxRocketMqIntegrationTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "ACCOUNT_ROCKETMQ_TEST_ENABLED", matches = "true")
    void publishesAndConsumesDuplicateEventsWithAStableEventId() throws Exception {
        String namesrvAddr = System.getenv("ACCOUNT_ROCKETMQ_NAMESRV_ADDR");
        if (namesrvAddr == null || namesrvAddr.isBlank()) {
            throw new IllegalStateException("ACCOUNT_ROCKETMQ_NAMESRV_ADDR is required for this integration test");
        }

        String suffix = UUID.randomUUID().toString().replace("-", "");
        String topic = "onecard-account-it-" + suffix;
        String eventId = UUID.randomUUID().toString();
        LinkedBlockingQueue<MessageExt> received = new LinkedBlockingQueue<>();
        DefaultMQProducer producer = new DefaultMQProducer("onecard-account-outbox-it-" + suffix);
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer("onecard-account-consumer-it-" + suffix);
        producer.setNamesrvAddr(namesrvAddr);
        consumer.setNamesrvAddr(namesrvAddr);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.subscribe(topic, "*");
        consumer.registerMessageListener((List<MessageExt> messages, ConsumeConcurrentlyContext context) -> {
            received.addAll(messages);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });

        try {
            producer.start();
            producer.send(new Message(topic, "WARMUP", "warmup-" + suffix,
                    "warmup".getBytes(StandardCharsets.UTF_8)));
            consumer.start();
            AccountOutboxConfiguration configuration = new AccountOutboxConfiguration();
            AccountEventPublisher publisher = configuration.accountEventPublisher(
                    producer, JsonMapper.builder().build(), topic, "");
            AccountOutboxEvent event = new AccountOutboxEvent(eventId, "operation-" + suffix, "FUNDS_CREDITED", 1,
                    "ACCOUNT", UUID.randomUUID().toString(), "{\"accountId\":\"opaque\"}", Instant.now());

            publisher.publish(event);
            publisher.publish(event);

            List<MessageExt> duplicates = new ArrayList<>();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (duplicates.size() < 2 && System.nanoTime() < deadline) {
                long remaining = deadline - System.nanoTime();
                MessageExt message = received.poll(remaining, TimeUnit.NANOSECONDS);
                if (message != null && eventId.equals(message.getKeys())) duplicates.add(message);
            }
            assertThat(duplicates).hasSize(2).allSatisfy(message -> {
                assertThat(message.getKeys()).isEqualTo(eventId);
                assertThat(new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                        .contains(eventId, "FUNDS_CREDITED");
            });
        } finally {
            consumer.shutdown();
            producer.shutdown();
        }
    }
}
