package com.onecard.transaction;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.transaction.service.RocketMqDeviceConsumptionDeadLetterReader;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.Message;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeviceConsumptionSecureDlqQueryIntegrationTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "TRANSACTION_SECURE_DLQ_QUERY_TEST_ENABLED", matches = "true")
    void dlqQueryIdentityCanReadOnlyItsConsumerGroupDeadLetterTopic() throws Exception {
        String namesrvAddress = requiredEnvironment("TRANSACTION_SECURE_DLQ_TEST_NAMESRV_ADDR");
        String topic = requiredEnvironment("TRANSACTION_SECURE_DLQ_TEST_TOPIC");
        String consumerGroup = requiredEnvironment("TRANSACTION_SECURE_DLQ_TEST_CONSUMER_GROUP");
        String tag = "PHASE5_DLQ_QUERY_" + UUID.randomUUID().toString().replace("-", "");
        UUID messageId = UUID.randomUUID();
        byte[] body = ("secure-dlq-query-test:" + messageId).getBytes(StandardCharsets.UTF_8);

        DefaultMQProducer deviceProducer = null;
        DefaultMQProducer replayQueryClient = null;
        DefaultMQPushConsumer transactionConsumer = null;
        boolean transactionConsumerStarted = false;
        boolean deviceProducerStarted = false;
        boolean replayQueryClientStarted = false;

        try {
            deviceProducer = producer(requiredEnvironment("TRANSACTION_SECURE_DLQ_TEST_DEVICE_GROUP"),
                    "TRANSACTION_SECURE_DLQ_TEST_DEVICE_ACCESS_KEY_FILE",
                    "TRANSACTION_SECURE_DLQ_TEST_DEVICE_SECRET_KEY_FILE",
                    "TRANSACTION_SECURE_DLQ_TEST_DEVICE_TLS_CONFIG_FILE", namesrvAddress);
            deviceProducer.start();
            deviceProducerStarted = true;

            replayQueryClient = producer("TRANSACTION_SECURE_DLQ_TEST_REPLAY",
                    "TRANSACTION_SECURE_DLQ_TEST_REPLAY_ACCESS_KEY_FILE",
                    "TRANSACTION_SECURE_DLQ_TEST_REPLAY_SECRET_KEY_FILE",
                    "TRANSACTION_SECURE_DLQ_TEST_REPLAY_TLS_CONFIG_FILE", namesrvAddress);
            replayQueryClient.start();
            replayQueryClientStarted = true;

            transactionConsumer = consumer(consumerGroup, namesrvAddress, topic, tag);
            transactionConsumer.start();
            transactionConsumerStarted = true;

            DefaultMQProducer queryClient = replayQueryClient;
            var sendResult = deviceProducer.send(new Message(topic, tag, messageId.toString(), body));
            assertThat(sendResult.getSendStatus()).isEqualTo(SendStatus.SEND_OK);

            RocketMqDeviceConsumptionDeadLetterReader deadLetterReader =
                    new RocketMqDeviceConsumptionDeadLetterReader(queryClient, consumerGroup, topic);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
            var deadLetter = deadLetterReader.find(messageId);
            while (deadLetter.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(1000);
                deadLetter = deadLetterReader.find(messageId);
            }

            assertThat(deadLetter).isPresent();
            assertThat(deadLetter.orElseThrow().messageKey()).isEqualTo(messageId.toString());
            assertThat(deadLetter.orElseThrow().retryTopic()).isEqualTo(topic);
            assertThat(deadLetter.orElseThrow().body()).isEqualTo(body);

            long endTime = System.currentTimeMillis();
            assertThatThrownBy(() -> queryClient.getDefaultMQProducerImpl().getmQClientFactory()
                    .getMQAdminImpl().queryMessage(topic, messageId.toString(), 8, 0, endTime))
                    .isInstanceOf(MQClientException.class);
            assertThatThrownBy(() -> queryClient.send(new Message(topic, tag,
                    UUID.randomUUID().toString(), "unauthorized".getBytes(StandardCharsets.UTF_8))))
                    .isInstanceOf(MQClientException.class);
        } finally {
            if (transactionConsumerStarted) transactionConsumer.shutdown();
            if (deviceProducerStarted) deviceProducer.shutdown();
            if (replayQueryClientStarted) replayQueryClient.shutdown();
        }
    }

    private DefaultMQProducer producer(String group, String accessKeyVariable, String secretKeyVariable,
            String tlsConfigVariable, String namesrvAddress) {
        DefaultMQProducer producer = new DefaultMQProducer(group,
                RocketMqClientSecurity.createAclHook(Path.of(requiredEnvironment(accessKeyVariable)),
                        Path.of(requiredEnvironment(secretKeyVariable))));
        RocketMqClientSecurity.enableMutualTls(producer, Path.of(requiredEnvironment(tlsConfigVariable)));
        producer.setNamesrvAddr(namesrvAddress);
        producer.setSendMsgTimeout(15000);
        producer.setRetryTimesWhenSendFailed(0);
        return producer;
    }

    private DefaultMQPushConsumer consumer(String consumerGroup, String namesrvAddress, String topic, String tag)
            throws MQClientException {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(consumerGroup,
                RocketMqClientSecurity.createAclHook(
                        Path.of(requiredEnvironment("TRANSACTION_SECURE_DLQ_TEST_TRANSACTION_ACCESS_KEY_FILE")),
                        Path.of(requiredEnvironment("TRANSACTION_SECURE_DLQ_TEST_TRANSACTION_SECRET_KEY_FILE"))));
        RocketMqClientSecurity.enableMutualTls(consumer,
                Path.of(requiredEnvironment("TRANSACTION_SECURE_DLQ_TEST_TRANSACTION_TLS_CONFIG_FILE")));
        consumer.setNamesrvAddr(namesrvAddress);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setMaxReconsumeTimes(0);
        consumer.subscribe(topic, tag);
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) ->
                ConsumeConcurrentlyStatus.RECONSUME_LATER);
        return consumer;
    }

    private String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for secure RocketMQ DLQ query testing");
        }
        return value;
    }
}
