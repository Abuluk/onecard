package com.onecard.device;

import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.entity.DeviceOutboxType;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.service.DeviceOutboxRelay;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "onecard.device.outbox.enabled=false",
        "onecard.security.issuer-uri=http://issuer.test/realms/onecard-dev",
        "onecard.security.audience=onecard-device-service",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks"
})
@ActiveProfiles("test")
class DeviceOutboxRelayRocketMqIntegrationTest {

    @Autowired
    private DeviceOutboxMapper outboxMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @EnabledIfEnvironmentVariable(named = "DEVICE_OUTBOX_FAULT_TEST_ENABLED", matches = "true")
    void publishesCommandAndStateSignalsToIndependentRocketMqTopics() throws Exception {
        String namesrvAddress = requiredEnvironment("DEVICE_OUTBOX_FAULT_TEST_NAMESRV_ADDR");
        String stateTopic = requiredEnvironment("DEVICE_OUTBOX_FAULT_TEST_STATE_TOPIC");
        String commandTopic = requiredEnvironment("DEVICE_OUTBOX_FAULT_TEST_COMMAND_TOPIC");
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String tenantId = "phase5-signal-" + suffix.substring(0, 12);
        String terminalId = "terminal-signal-" + suffix.substring(0, 12);
        UUID stateEventId = UUID.randomUUID();
        UUID stateMessageId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID commandEventId = UUID.randomUUID();
        Instant now = Instant.now();
        DeviceOutboxEvent state = new DeviceOutboxEvent(stateEventId, tenantId, terminalId, stateMessageId, 7,
                DeviceOutboxType.DEVICE_STATE, 1, "{\"signalType\":\"CONNECTION_ONLINE\",\"stateVersion\":7}", now);
        DeviceOutboxEvent command = new DeviceOutboxEvent(commandEventId, tenantId, terminalId, commandId, 3,
                DeviceOutboxType.DEVICE_COMMAND, 1, "{\"commandId\":\"" + commandId
                        + "\",\"commandVersion\":3}", now);
        DefaultMQProducer producer = new DefaultMQProducer("device-outbox-signal-producer-" + suffix);
        DefaultMQPushConsumer stateConsumer = new DefaultMQPushConsumer("device-state-consumer-" + suffix);
        DefaultMQPushConsumer commandConsumer = new DefaultMQPushConsumer("device-command-consumer-" + suffix);
        LinkedBlockingQueue<MessageExt> stateMessages = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<MessageExt> commandMessages = new LinkedBlockingQueue<>();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        boolean producerStarted = false;
        boolean stateConsumerStarted = false;
        boolean commandConsumerStarted = false;

        producer.setNamesrvAddr(namesrvAddress);
        producer.setSendMsgTimeout(5000);
        stateConsumer.setNamesrvAddr(namesrvAddress);
        commandConsumer.setNamesrvAddr(namesrvAddress);
        stateConsumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        commandConsumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        stateConsumer.subscribe(stateTopic, DeviceOutboxType.DEVICE_STATE.name());
        commandConsumer.subscribe(commandTopic, DeviceOutboxType.DEVICE_COMMAND.name());
        stateConsumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            stateMessages.addAll(messages);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        commandConsumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            commandMessages.addAll(messages);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });

        try {
            producer.start();
            producerStarted = true;
            stateConsumer.start();
            stateConsumerStarted = true;
            commandConsumer.start();
            commandConsumerStarted = true;
            jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                            + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                            + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, 'signal-test', ?, "
                            + "'ACTIVE', ?, ?)", tenantId, terminalId, "e".repeat(64),
                    java.sql.Timestamp.from(now.plusSeconds(3600)), java.sql.Timestamp.from(now),
                    java.sql.Timestamp.from(now));
            outboxMapper.insert(command, now);
            outboxMapper.insert(state, now);
            DeviceOutboxRelay relay = new DeviceOutboxRelay(outboxMapper, producer,
                    "unused-consumption", "unused-access", "unused-verification", stateTopic, commandTopic,
                    10, 3, 3, 3, 20, 100, 250, 250, 100, meterRegistry);

            relay.publishPendingCommands();
            relay.publishPendingDeviceState();

            MessageExt receivedCommand = commandMessages.poll(20, TimeUnit.SECONDS);
            MessageExt receivedState = stateMessages.poll(20, TimeUnit.SECONDS);
            assertThat(receivedCommand).isNotNull();
            assertThat(receivedCommand.getTopic()).isEqualTo(commandTopic);
            assertThat(receivedCommand.getTags()).isEqualTo(DeviceOutboxType.DEVICE_COMMAND.name());
            assertThat(receivedCommand.getKeys()).isEqualTo(commandId.toString());
            assertThat(new String(receivedCommand.getBody(), StandardCharsets.UTF_8)).contains(commandId.toString());
            assertThat(receivedState).isNotNull();
            assertThat(receivedState.getTopic()).isEqualTo(stateTopic);
            assertThat(receivedState.getTags()).isEqualTo(DeviceOutboxType.DEVICE_STATE.name());
            assertThat(receivedState.getKeys()).isEqualTo(stateMessageId.toString());
            assertThat(new String(receivedState.getBody(), StandardCharsets.UTF_8))
                    .contains("CONNECTION_ONLINE");
            assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_outbox WHERE event_id = ?",
                    String.class, commandEventId.toString())).isEqualTo("PUBLISHED");
            assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_outbox WHERE event_id = ?",
                    String.class, stateEventId.toString())).isEqualTo("PUBLISHED");
        } finally {
            if (commandConsumerStarted) commandConsumer.shutdown();
            if (stateConsumerStarted) stateConsumer.shutdown();
            if (producerStarted) producer.shutdown();
            meterRegistry.close();
            jdbc.update("DELETE FROM device_outbox WHERE event_id IN (?, ?)",
                    commandEventId.toString(), stateEventId.toString());
            jdbc.update("DELETE FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                    tenantId, terminalId);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DEVICE_OUTBOX_FAULT_TEST_ENABLED", matches = "true")
    void persistsFailedPublishAndDrainsTheEventAfterBrokerRestart() throws Exception {
        String namesrvAddress = requiredEnvironment("DEVICE_OUTBOX_FAULT_TEST_NAMESRV_ADDR");
        String topic = requiredEnvironment("DEVICE_OUTBOX_FAULT_TEST_TOPIC");
        Path coordinationDirectory = Path.of(requiredEnvironment("DEVICE_OUTBOX_FAULT_TEST_COORDINATION_DIR"));
        UUID eventId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        DeviceOutboxEvent event = new DeviceOutboxEvent(eventId, "phase5-fault-test", "terminal-fault-test",
                messageId, 1, DeviceEventType.CONSUMPTION, 1, "{\"marker\":\"device-outbox-fault-test\"}",
                Instant.now());
        DefaultMQProducer producer = new DefaultMQProducer("device-outbox-fault-producer");
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(
                "device-outbox-fault-consumer-" + UUID.randomUUID().toString().replace("-", ""));
        LinkedBlockingQueue<MessageExt> receivedMessages = new LinkedBlockingQueue<>();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        boolean producerStarted = false;
        boolean consumerStarted = false;

        producer.setNamesrvAddr(namesrvAddress);
        producer.setSendMsgTimeout(3000);
        producer.setRetryTimesWhenSendFailed(0);
        consumer.setNamesrvAddr(namesrvAddress);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.subscribe(topic, DeviceEventType.CONSUMPTION.name());
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            receivedMessages.addAll(messages);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });

        try {
            producer.start();
            producerStarted = true;
            consumer.start();
            consumerStarted = true;
            Instant registeredAt = Instant.now();
            jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                            + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                            + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, 'fault-test', ?, "
                            + "'ACTIVE', ?, ?)",
                    event.tenantId(), event.terminalId(), "f".repeat(64),
                    java.sql.Timestamp.from(registeredAt.plusSeconds(3600)),
                    java.sql.Timestamp.from(registeredAt), java.sql.Timestamp.from(registeredAt));
            outboxMapper.insert(event, Instant.now());
            writeMarker(coordinationDirectory, "ready");

            waitForMarker(coordinationDirectory, "broker-stopped", 90);
            DeviceOutboxRelay relay = new DeviceOutboxRelay(outboxMapper, producer, topic, topic, topic,
                    10, 3, 20, 100, 250, meterRegistry);
            relay.publishPending();

            assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_outbox WHERE event_id = ?",
                    String.class, eventId.toString())).isEqualTo("PENDING");
            assertThat(jdbc.queryForObject("SELECT attempts FROM device_outbox WHERE event_id = ?",
                    Integer.class, eventId.toString())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT last_error FROM device_outbox WHERE event_id = ?",
                    String.class, eventId.toString())).isNotBlank();
            assertThat(jdbc.queryForObject("SELECT claimed_until FROM device_outbox WHERE event_id = ?",
                    java.sql.Timestamp.class, eventId.toString())).isNull();
            writeMarker(coordinationDirectory, "failure-observed");

            waitForMarker(coordinationDirectory, "broker-restarted", 120);
            Instant recoveryDeadline = Instant.now().plusSeconds(90);
            while (!"PUBLISHED".equals(jdbc.queryForObject(
                    "SELECT delivery_status FROM device_outbox WHERE event_id = ?", String.class,
                    eventId.toString())) && Instant.now().isBefore(recoveryDeadline)) {
                relay.publishPending();
                Thread.sleep(250);
            }

            MessageExt received = receivedMessages.poll(20, TimeUnit.SECONDS);
            assertThat(received).isNotNull();
            assertThat(received.getTopic()).isEqualTo(topic);
            assertThat(received.getTags()).isEqualTo(DeviceEventType.CONSUMPTION.name());
            assertThat(received.getKeys()).isEqualTo(messageId.toString());
            assertThat(received.getUserProperty("tenantId")).isEqualTo(event.tenantId());
            assertThat(received.getUserProperty("terminalId")).isEqualTo(event.terminalId());
            assertThat(received.getUserProperty("localSeqNo")).isEqualTo("1");
            assertThat(new String(received.getBody(), StandardCharsets.UTF_8)).isEqualTo(event.payloadJson());
            assertThat(receivedMessages.poll(1, TimeUnit.SECONDS)).isNull();
            assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_outbox WHERE event_id = ?",
                    String.class, eventId.toString())).isEqualTo("PUBLISHED");
            assertThat(jdbc.queryForObject("SELECT attempts FROM device_outbox WHERE event_id = ?",
                    Integer.class, eventId.toString())).isGreaterThanOrEqualTo(2);
            int attempts = jdbc.queryForObject("SELECT attempts FROM device_outbox WHERE event_id = ?",
                    Integer.class, eventId.toString());
            writeMarker(coordinationDirectory, "delivery-confirmed", "status=PUBLISHED\nattempts=" + attempts);
        } finally {
            if (consumerStarted) consumer.shutdown();
            if (producerStarted) producer.shutdown();
            meterRegistry.close();
            jdbc.update("DELETE FROM device_outbox WHERE event_id = ?", eventId.toString());
            jdbc.update("DELETE FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                    event.tenantId(), event.terminalId());
        }
    }

    private static void waitForMarker(Path coordinationDirectory, String marker, int timeoutSeconds)
            throws Exception {
        Path markerPath = coordinationDirectory.resolve(marker);
        Instant deadline = Instant.now().plusSeconds(timeoutSeconds);
        while (!Files.exists(markerPath)) {
            if (Instant.now().isAfter(deadline)) throw new IllegalStateException("Timed out waiting for " + marker);
            Thread.sleep(100);
        }
    }

    private static void writeMarker(Path coordinationDirectory, String marker) throws Exception {
        writeMarker(coordinationDirectory, marker, "ready");
    }

    private static void writeMarker(Path coordinationDirectory, String marker, String content) throws Exception {
        Files.writeString(coordinationDirectory.resolve(marker), content);
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
