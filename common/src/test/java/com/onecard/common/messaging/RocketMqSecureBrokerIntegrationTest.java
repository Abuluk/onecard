package com.onecard.common.messaging;

import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.junit.jupiter.api.Test;
import org.apache.rocketmq.client.producer.SendStatus;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RocketMqSecureBrokerIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    @EnabledIfEnvironmentVariable(named = "ROCKETMQ_SECURE_INTEGRATION_TEST_ENABLED", matches = "true")
    void acceptsMutualTlsAndAclAndRejectsInvalidAclCredentials() throws Exception {
        String namesrvAddress = requiredEnvironment("ROCKETMQ_SECURE_TEST_NAMESRV_ADDR");
        String topic = requiredEnvironment("ROCKETMQ_SECURE_TEST_TOPIC");
        Path accessKeyFile = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_ACCESS_KEY_FILE"));
        Path secretKeyFile = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_SECRET_KEY_FILE"));
        Path tlsConfigFile = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_TLS_CONFIG_FILE"));
        Path consumerAccessKeyFile = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_CONSUMER_ACCESS_KEY_FILE"));
        Path consumerSecretKeyFile = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_CONSUMER_SECRET_KEY_FILE"));
        Path consumerTlsConfigFile = Path.of(requiredEnvironment("ROCKETMQ_SECURE_TEST_CONSUMER_TLS_CONFIG_FILE"));
        String messageTag = "SECURITY_SMOKE_" + UUID.randomUUID().toString().replace("-", "");
        String messageKey = UUID.randomUUID().toString();
        byte[] messageBody = "authorized".getBytes(StandardCharsets.UTF_8);

        DefaultMQProducer authorizedProducer = producer("secure-it-authorized", accessKeyFile, secretKeyFile,
                tlsConfigFile, namesrvAddress);
        try {
            authorizedProducer.start();
            var sendResult = authorizedProducer.send(new Message(topic, messageTag,
                    messageKey, messageBody));
            assertThat(sendResult.getSendStatus()).isEqualTo(SendStatus.SEND_OK);
        } finally {
            authorizedProducer.shutdown();
        }

        LinkedBlockingQueue<MessageExt> receivedMessages = new LinkedBlockingQueue<>();
        DefaultMQPushConsumer authorizedConsumer = new DefaultMQPushConsumer("secure-it-access-consumer",
                RocketMqClientSecurity.createAclHook(consumerAccessKeyFile, consumerSecretKeyFile));
        RocketMqClientSecurity.enableMutualTls(authorizedConsumer, consumerTlsConfigFile);
        authorizedConsumer.setNamesrvAddr(namesrvAddress);
        authorizedConsumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        authorizedConsumer.setConsumeMessageBatchMaxSize(1);
        authorizedConsumer.subscribe(topic, messageTag);
        authorizedConsumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            receivedMessages.addAll(messages);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        try {
            authorizedConsumer.start();
            MessageExt receivedMessage = receivedMessages.poll(10, TimeUnit.SECONDS);
            assertThat(receivedMessage).isNotNull();
            assertThat(receivedMessage.getKeys()).isEqualTo(messageKey);
            assertThat(receivedMessage.getBody()).isEqualTo(messageBody);
        } finally {
            authorizedConsumer.shutdown();
        }

        Path invalidAccessKeyFile = Files.writeString(temporaryDirectory.resolve("invalid-access-key"), "invalid-ak");
        Path invalidSecretKeyFile = Files.writeString(temporaryDirectory.resolve("invalid-secret-key"), "invalid-sk");
        DefaultMQProducer unauthorizedProducer = producer("secure-it-unauthorized", invalidAccessKeyFile,
                invalidSecretKeyFile, tlsConfigFile, namesrvAddress);
        unauthorizedProducer.setRetryTimesWhenSendFailed(0);
        try {
            unauthorizedProducer.start();
            assertThatThrownBy(() -> unauthorizedProducer.send(new Message(topic, "SECURITY_SMOKE",
                    UUID.randomUUID().toString(), "unauthorized".getBytes(StandardCharsets.UTF_8))))
                    .isInstanceOf(MQClientException.class);
        } finally {
            unauthorizedProducer.shutdown();
        }
    }

    private DefaultMQProducer producer(String group, Path accessKeyFile, Path secretKeyFile, Path tlsConfigFile,
            String namesrvAddress) {
        var producer = new DefaultMQProducer(group,
                RocketMqClientSecurity.createAclHook(accessKeyFile, secretKeyFile));
        RocketMqClientSecurity.enableMutualTls(producer, tlsConfigFile);
        producer.setNamesrvAddr(namesrvAddress);
        producer.setSendMsgTimeout(3000);
        return producer;
    }

    private String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for secure RocketMQ integration testing");
        }
        return value;
    }
}
