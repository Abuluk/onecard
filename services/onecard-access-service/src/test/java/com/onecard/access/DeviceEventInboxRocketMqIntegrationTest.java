package com.onecard.access;

import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.access.service.AccessSecurityAuditEventService;
import com.onecard.access.mapper.DeviceEventInboxMapper;
import com.onecard.access.service.DeviceEventInboxService;
import com.onecard.access.service.DeviceEventMessageListener;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceEventInboxRocketMqIntegrationTest {

    private static final String TENANT_ID = "phase5-access-mq-test";
    private static final String TERMINAL_ID = "terminal-access-mq-test";

    @Test
    @EnabledIfEnvironmentVariable(named = "DEVICE_EVENT_ROCKETMQ_TEST_ENABLED", matches = "true")
    void consumesSeparatedEventTopicsAndDeduplicatesTheSameAccessEnvelope() throws Exception {
        String namesrvAddress = requiredEnvironment("DEVICE_EVENT_ROCKETMQ_TEST_NAMESRV_ADDR");
        String accessTopic = requiredEnvironment("DEVICE_EVENT_ROCKETMQ_ACCESS_TOPIC");
        String verificationTopic = requiredEnvironment("DEVICE_EVENT_ROCKETMQ_VERIFICATION_TOPIC");
        UUID accessMessageId = UUID.randomUUID();
        UUID verificationMessageId = UUID.randomUUID();
        JsonMapper jsonMapper = JsonMapper.builder().build();
        byte[] accessBody = event(jsonMapper, DeviceEventType.ACCESS, accessMessageId, 1);
        byte[] verificationBody = event(jsonMapper, DeviceEventType.VERIFICATION, verificationMessageId, 2);
        String databaseName = "access_device_mq_it_" + UUID.randomUUID().toString().replace("-", "");
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        ValidatorFactory validatorFactory = Validation.buildDefaultValidatorFactory();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        DefaultMQProducer producer = new DefaultMQProducer("access-device-event-it-producer-"
                + UUID.randomUUID().toString().replace("-", ""));
        DefaultMQPushConsumer accessConsumer = null;
        DefaultMQPushConsumer verificationConsumer = null;
        boolean producerStarted = false;
        boolean accessConsumerStarted = false;
        boolean verificationConsumerStarted = false;
        boolean databaseMigrated = false;

        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            databaseMigrated = true;
            TransactionTemplate transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
            DeviceEventInboxService inboxService = new DeviceEventInboxService(new DeviceEventInboxMapper(jdbc),
                    new AccessSecurityAuditEventService(new AccessSecurityAuditEventMapper(jdbc)), jsonMapper,
                    validatorFactory.getValidator(),
                    Clock.systemUTC()) {
                @Override
                public DeviceEventInboxService.Receipt accept(byte[] body, DeviceEventType expectedType) {
                    return transactions.execute(status -> super.accept(body, expectedType));
                }
            };
            LinkedBlockingQueue<MessageExt> receivedMessages = new LinkedBlockingQueue<>();
            accessConsumer = consumer(namesrvAddress, accessTopic, DeviceEventType.ACCESS, inboxService,
                    receivedMessages);
            verificationConsumer = consumer(namesrvAddress, verificationTopic, DeviceEventType.VERIFICATION,
                    inboxService, receivedMessages);

            producer.setNamesrvAddr(namesrvAddress);
            producer.setSendMsgTimeout(3000);
            accessConsumer.start();
            accessConsumerStarted = true;
            verificationConsumer.start();
            verificationConsumerStarted = true;
            producer.start();
            producerStarted = true;

            producer.send(message(accessTopic, DeviceEventType.ACCESS, accessMessageId, accessBody));
            assertMessage(receivedMessages.poll(30, TimeUnit.SECONDS), accessTopic, accessMessageId);
            producer.send(message(accessTopic, DeviceEventType.ACCESS, accessMessageId, accessBody));
            assertMessage(receivedMessages.poll(30, TimeUnit.SECONDS), accessTopic, accessMessageId);
            producer.send(message(verificationTopic, DeviceEventType.VERIFICATION, verificationMessageId,
                    verificationBody));
            assertMessage(receivedMessages.poll(30, TimeUnit.SECONDS), verificationTopic, verificationMessageId);

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_event_inbox "
                            + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, TENANT_ID, TERMINAL_ID))
                    .isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_event_inbox "
                            + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ? AND event_type = 'ACCESS'",
                    Integer.class, TENANT_ID, TERMINAL_ID, accessMessageId.toString())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_event_inbox "
                            + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ? AND event_type = 'VERIFICATION'",
                    Integer.class, TENANT_ID, TERMINAL_ID, verificationMessageId.toString())).isEqualTo(1);
        } finally {
            if (verificationConsumerStarted) verificationConsumer.shutdown();
            if (accessConsumerStarted) accessConsumer.shutdown();
            if (producerStarted) producer.shutdown();
            if (databaseMigrated) {
                jdbc.update("DELETE FROM device_event_inbox WHERE tenant_id = ? AND terminal_id = ?",
                        TENANT_ID, TERMINAL_ID);
            }
            validatorFactory.close();
            dataSource.destroy();
        }
    }

    private static DefaultMQPushConsumer consumer(String namesrvAddress, String topic, DeviceEventType eventType,
            DeviceEventInboxService inboxService, LinkedBlockingQueue<MessageExt> receivedMessages) throws Exception {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer("access-device-event-it-"
                + eventType.name().toLowerCase() + "-" + UUID.randomUUID().toString().replace("-", ""));
        consumer.setNamesrvAddr(namesrvAddress);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.subscribe(topic, eventType.name());
        DeviceEventMessageListener listener = new DeviceEventMessageListener(inboxService, eventType);
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            ConsumeConcurrentlyStatus status = listener.consumeMessage(messages, context);
            if (status == ConsumeConcurrentlyStatus.CONSUME_SUCCESS) receivedMessages.addAll(messages);
            return status;
        });
        return consumer;
    }

    private static void assertMessage(MessageExt message, String topic, UUID messageId) {
        assertThat(message).isNotNull();
        assertThat(message.getTopic()).isEqualTo(topic);
        assertThat(message.getKeys()).isEqualTo(messageId.toString());
    }

    private static Message message(String topic, DeviceEventType eventType, UUID messageId, byte[] body) {
        return new Message(topic, eventType.name(), messageId.toString(), body);
    }

    private static byte[] event(JsonMapper jsonMapper, DeviceEventType eventType, UUID messageId, long localSeqNo)
            throws Exception {
        ObjectNode payload = jsonMapper.createObjectNode();
        if (eventType == DeviceEventType.ACCESS) {
            payload.put("direction", "IN");
            payload.put("readerId", "reader-1");
        } else {
            payload.put("caseId", "case-1");
            payload.put("result", "MATCHED");
        }
        String payloadJson = jsonMapper.writeValueAsString(payload);
        DeviceEventDTO event = new DeviceEventDTO(TENANT_ID, TERMINAL_ID, messageId, 1, localSeqNo,
                sha256(payloadJson), Instant.now(), Instant.now(), eventType, payload);
        return jsonMapper.writeValueAsBytes(event);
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
