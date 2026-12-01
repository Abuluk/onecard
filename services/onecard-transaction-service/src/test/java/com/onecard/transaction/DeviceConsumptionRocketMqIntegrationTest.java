package com.onecard.transaction;

import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.transaction.mapper.DeviceConsumptionInboxMapper;
import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import com.onecard.transaction.service.DeviceConsumptionMessageListener;
import com.onecard.transaction.service.TransactionDebitService;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class DeviceConsumptionRocketMqIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    @EnabledIfEnvironmentVariable(named = "TRANSACTION_DEVICE_ROCKETMQ_TEST_ENABLED", matches = "true")
    void retriesDownstreamFailureAndDeduplicatesAProcessedConsumptionEvent() throws Exception {
        String namesrvAddress = requiredEnvironment("TRANSACTION_DEVICE_ROCKETMQ_TEST_NAMESRV_ADDR");
        String topic = requiredEnvironment("TRANSACTION_DEVICE_ROCKETMQ_TEST_TOPIC");
        UUID messageId = UUID.randomUUID();
        String operationId = "phase5-school:" + "terminal-consumer:" + messageId;
        byte[] body = event(messageId);
        String databaseName = "transaction_device_mq_it_" + UUID.randomUUID().toString().replace("-", "");
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Path migrationDirectory = Files.createDirectory(temporaryDirectory.resolve("migration"));
        Path migrationFile = migrationDirectory.resolve("V10__device_consumption_inbox.sql");
        try (InputStream migration = getClass().getResourceAsStream("/db/migration/V10__device_consumption_inbox.sql")) {
            if (migration == null) throw new IllegalStateException("V10 device inbox migration was not found");
            Files.copy(migration, migrationFile);
        }
        String migrationLocation = "filesystem:" + migrationDirectory.toAbsolutePath().toString().replace("\\", "/");
        Flyway.configure().dataSource(dataSource).locations(migrationLocation).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        DeviceConsumptionInboxMapper inboxMapper = new DeviceConsumptionInboxMapper(jdbc);
        TransactionDebitService transactionService = Mockito.mock(TransactionDebitService.class);
        AtomicInteger debitAttempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (debitAttempts.incrementAndGet() == 1) {
                throw new IllegalStateException("synthetic downstream failure");
            }
            return null;
        }).when(transactionService).submit(any(DebitFundsDTO.class));
        DeviceConsumptionEventHandler handler = new DeviceConsumptionEventHandler(JsonMapper.builder().build(),
                inboxMapper, transactionService);
        DeviceConsumptionMessageListener listener = new DeviceConsumptionMessageListener(handler);
        LinkedBlockingQueue<MessageExt> acknowledgedMessages = new LinkedBlockingQueue<>();
        String consumerGroup = "device-consumption-it-" + UUID.randomUUID().toString().replace("-", "");
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(consumerGroup);
        DefaultMQProducer producer = new DefaultMQProducer("device-consumption-it-producer-"
                + UUID.randomUUID().toString().replace("-", ""));
        DefaultMQPushConsumer deadLetterConsumer = new DefaultMQPushConsumer("device-consumption-dlq-reader-"
                + UUID.randomUUID().toString().replace("-", ""));
        LinkedBlockingQueue<MessageExt> deadLetterMessages = new LinkedBlockingQueue<>();
        boolean consumerStarted = false;
        boolean producerStarted = false;
        boolean deadLetterConsumerStarted = false;

        consumer.setNamesrvAddr(namesrvAddress);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setMaxReconsumeTimes(1);
        consumer.subscribe(topic, "CONSUMPTION");
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            ConsumeConcurrentlyStatus status = listener.consumeMessage(messages, context);
            if (status == ConsumeConcurrentlyStatus.CONSUME_SUCCESS) acknowledgedMessages.addAll(messages);
            return status;
        });
        producer.setNamesrvAddr(namesrvAddress);
        producer.setSendMsgTimeout(3000);
        deadLetterConsumer.setNamesrvAddr(namesrvAddress);
        deadLetterConsumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        deadLetterConsumer.setConsumeMessageBatchMaxSize(1);
        deadLetterConsumer.subscribe("%DLQ%" + consumerGroup, "*");
        deadLetterConsumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            deadLetterMessages.addAll(messages);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });

        try {
            consumer.start();
            consumerStarted = true;
            deadLetterConsumer.start();
            deadLetterConsumerStarted = true;
            producer.start();
            producerStarted = true;

            producer.send(message(topic, messageId, body));
            MessageExt retriedMessage = acknowledgedMessages.poll(30, TimeUnit.SECONDS);
            assertThat(retriedMessage).isNotNull();
            assertThat(retriedMessage.getKeys()).isEqualTo(messageId.toString());
            assertThat(jdbc.queryForObject("SELECT processing_status FROM device_consumption_inbox "
                            + "WHERE message_id = ?", String.class, messageId.toString()))
                    .isEqualTo("PROCESSED");
            assertThat(jdbc.queryForObject("SELECT attempts FROM device_consumption_inbox WHERE message_id = ?",
                    Integer.class, messageId.toString())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT last_error FROM device_consumption_inbox WHERE message_id = ?",
                    String.class, messageId.toString())).isNull();

            producer.send(message(topic, messageId, body));
            MessageExt duplicateMessage = acknowledgedMessages.poll(20, TimeUnit.SECONDS);
            assertThat(duplicateMessage).isNotNull();
            assertThat(duplicateMessage.getKeys()).isEqualTo(messageId.toString());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_consumption_inbox WHERE message_id = ?",
                    Integer.class, messageId.toString())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT attempts FROM device_consumption_inbox WHERE message_id = ?",
                    Integer.class, messageId.toString())).isEqualTo(1);

            ArgumentCaptor<DebitFundsDTO> debitRequest = ArgumentCaptor.forClass(DebitFundsDTO.class);
            verify(transactionService, times(2)).submit(debitRequest.capture());
            assertThat(debitRequest.getAllValues()).extracting(DebitFundsDTO::operationId)
                    .containsExactly(operationId, operationId);

            UUID poisonMessageId = UUID.randomUUID();
            byte[] poisonBody = "invalid-consumption-payload".getBytes(StandardCharsets.UTF_8);
            producer.send(message(topic, poisonMessageId, poisonBody));
            MessageExt deadLetter = deadLetterMessages.poll(90, TimeUnit.SECONDS);
            assertThat(deadLetter).isNotNull();
            assertThat(deadLetter.getKeys()).isEqualTo(poisonMessageId.toString());
            assertThat(deadLetter.getBody()).isEqualTo(poisonBody);
        } finally {
            if (deadLetterConsumerStarted) deadLetterConsumer.shutdown();
            if (consumerStarted) consumer.shutdown();
            if (producerStarted) producer.shutdown();
            jdbc.update("DELETE FROM device_consumption_inbox WHERE message_id = ?", messageId.toString());
            dataSource.destroy();
        }
    }

    private static Message message(String topic, UUID messageId, byte[] body) {
        return new Message(topic, "CONSUMPTION", messageId.toString(), body);
    }

    private static byte[] event(UUID messageId) throws Exception {
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\","
                + "\"amount\":\"10.00\",\"currency\":\"CNY\",\"sourceRef\":\"synthetic-receipt\"}";
        String operationPayloadDigest = sha256(payload);
        String body = "{\"tenantId\":\"phase5-school\",\"terminalId\":\"terminal-consumer\","
                + "\"messageId\":\"" + messageId + "\",\"schemaVersion\":1,\"localSeqNo\":1,"
                + "\"payloadDigest\":\"" + operationPayloadDigest + "\","
                + "\"issuedAt\":\"2026-12-01T00:00:00Z\",\"occurredAt\":\"2026-12-01T00:00:00Z\","
                + "\"eventType\":\"CONSUMPTION\",\"payload\":" + payload + "}";
        return body.getBytes(StandardCharsets.UTF_8);
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
