package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.common.messaging.RocketMqClientSecurity;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

class NotificationBrokerDlqIntegrationTest {
    private static final String CONSUMER_GROUP = "secure-it-access-consumer";

    @Test
    @EnabledIfEnvironmentVariable(named = "ROCKETMQ_NOTIFICATION_DLQ_INTEGRATION_TEST_ENABLED", matches = "true")
    void retrievesAnExhaustedMessageFromDlqAndReplaysIt() throws Exception {
        String namesrv = requiredEnvironment("ROCKETMQ_SECURE_TEST_NAMESRV_ADDR");
        String topic = requiredEnvironment("ROCKETMQ_SECURE_TEST_TOPIC");
        Path producerAccessKey = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_ACCESS_KEY_FILE"));
        Path producerSecretKey = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_SECRET_KEY_FILE"));
        Path producerTlsConfig = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_TLS_CONFIG_FILE"));
        Path consumerAccessKey = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_CONSUMER_ACCESS_KEY_FILE"));
        Path consumerSecretKey = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_CONSUMER_SECRET_KEY_FILE"));
        Path consumerTlsConfig = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_CONSUMER_TLS_CONFIG_FILE"));
        String tag = "PHASE9_DLQ_" + UUID.randomUUID().toString().replace("-", "");
        String recoveryTag = tag + "_RECOVERED";
        String messageKey = UUID.randomUUID().toString();
        byte[] messageBody = "phase9-dlq-recovery".getBytes(StandardCharsets.UTF_8);
        LinkedBlockingQueue<MessageExt> failedDeliveries = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<MessageExt> deadLetters = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<MessageExt> recoveredMessages = new LinkedBlockingQueue<>();
        DefaultMQProducer producer = producer(producerAccessKey, producerSecretKey, producerTlsConfig, namesrv);
        DefaultMQPushConsumer failingConsumer = consumer(consumerAccessKey, consumerSecretKey, consumerTlsConfig,
                namesrv, topic, tag, (messages, context) -> {
                    failedDeliveries.addAll(messages);
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                });
        try {
            producer.start();
            failingConsumer.start();
            var result = producer.send(new Message(topic, tag, messageKey, messageBody));
            assertThat(result.getSendStatus().name()).isEqualTo("SEND_OK");
            assertThat(failedDeliveries.poll(20, TimeUnit.SECONDS)).isNotNull();
            assertThat(failedDeliveries.poll(30, TimeUnit.SECONDS)).isNotNull();
        } finally {
            failingConsumer.shutdown();
        }

        DefaultMQPushConsumer dlqConsumer = consumer(consumerAccessKey, consumerSecretKey, consumerTlsConfig,
                namesrv, "%DLQ%" + CONSUMER_GROUP, "*", (messages, context) -> {
                    deadLetters.addAll(messages);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                });
        DefaultMQPushConsumer recoveryConsumer = consumer(consumerAccessKey, consumerSecretKey, consumerTlsConfig,
                namesrv, topic, recoveryTag, (messages, context) -> {
                    recoveredMessages.addAll(messages);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                });
        try {
            dlqConsumer.start();
            MessageExt deadLetter = pollBody(deadLetters, messageBody, 40);
            assertThat(deadLetter).isNotNull();

            dlqConsumer.shutdown();
            recoveryConsumer.start();
            var replay = producer.send(new Message(topic, recoveryTag, messageKey, deadLetter.getBody()));
            assertThat(replay.getSendStatus().name()).isEqualTo("SEND_OK");
            MessageExt recovered = pollKey(recoveredMessages, messageKey, 20);
            assertThat(recovered).isNotNull();
            assertThat(recovered.getBody()).isEqualTo(messageBody);
        } finally {
            recoveryConsumer.shutdown();
            dlqConsumer.shutdown();
            producer.shutdown();
        }
    }

    private static DefaultMQPushConsumer consumer(Path accessKeyFile, Path secretKeyFile, Path tlsConfigFile,
            String namesrv, String topic, String tag, MessageListenerConcurrently listener) throws Exception {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(CONSUMER_GROUP,
                RocketMqClientSecurity.createAclHook(accessKeyFile, secretKeyFile));
        RocketMqClientSecurity.enableMutualTls(consumer, tlsConfigFile);
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setMaxReconsumeTimes(1);
        consumer.subscribe(topic, tag);
        consumer.registerMessageListener(listener);
        return consumer;
    }

    private static DefaultMQProducer producer(Path accessKeyFile, Path secretKeyFile, Path tlsConfigFile,
            String namesrv) {
        DefaultMQProducer producer = new DefaultMQProducer("onecard-transaction-notification-outbox",
                RocketMqClientSecurity.createAclHook(accessKeyFile, secretKeyFile));
        RocketMqClientSecurity.enableMutualTls(producer, tlsConfigFile);
        producer.setNamesrvAddr(namesrv);
        producer.setSendMsgTimeout(5000);
        return producer;
    }

    private static MessageExt pollBody(LinkedBlockingQueue<MessageExt> messages, byte[] expectedBody, int timeoutSeconds)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < deadline) {
            MessageExt message = messages.poll(1, TimeUnit.SECONDS);
            if (message != null && Arrays.equals(expectedBody, message.getBody())) return message;
        }
        return null;
    }

    private static MessageExt pollKey(LinkedBlockingQueue<MessageExt> messages, String expectedKey, int timeoutSeconds)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < deadline) {
            MessageExt message = messages.poll(1, TimeUnit.SECONDS);
            if (message != null && expectedKey.equals(message.getKeys())) return message;
        }
        return null;
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
