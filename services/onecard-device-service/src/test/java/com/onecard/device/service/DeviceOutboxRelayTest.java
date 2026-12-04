package com.onecard.device.service;

import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.entity.DeviceOutboxType;
import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceOutboxMapper.Pending;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceOutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    @Mock
    private DeviceOutboxMapper mapper;

    @Mock
    private DefaultMQProducer producer;

    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
    }

    @AfterEach
    void closeMeterRegistry() {
        meterRegistry.close();
    }

    @ParameterizedTest
    @EnumSource(DeviceEventType.class)
    void publishesToTheEventTypeTopicWithStableMessageMetadata(DeviceEventType eventType) throws Exception {
        DeviceOutboxEvent event = event(eventType);
        Pending pending = new Pending(event, 0);
        if (eventType == DeviceEventType.CONSUMPTION) {
            when(mapper.pendingConsumption(eq(10), any(Instant.class))).thenReturn(List.of(pending));
        } else {
            when(mapper.pendingBackground(eq(3), any(Instant.class))).thenReturn(List.of(pending));
        }
        when(mapper.claim(eq(pending), any(Instant.class), eq(60))).thenReturn(true);
        SendResult sendResult = mock(SendResult.class);
        when(sendResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(producer.send(any(Message.class))).thenReturn(sendResult);
        when(mapper.published(eq(pending), any(Instant.class))).thenReturn(true);
        DeviceOutboxRelay relay = relay(10);

        publish(relay, eventType);

        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(producer).send(sent.capture());
        Message message = sent.getValue();
        assertThat(message.getTopic()).isEqualTo(topic(eventType));
        assertThat(message.getTags()).isEqualTo(eventType.name());
        assertThat(message.getKeys()).isEqualTo(event.messageId().toString());
        assertThat(new String(message.getBody(), StandardCharsets.UTF_8)).isEqualTo(event.payloadJson());
        assertThat(message.getUserProperty("tenantId")).isEqualTo(event.tenantId());
        assertThat(message.getUserProperty("terminalId")).isEqualTo(event.terminalId());
        assertThat(message.getUserProperty("localSeqNo")).isEqualTo(Long.toString(event.localSeqNo()));
        assertThat(message.getUserProperty("schemaVersion")).isEqualTo(Integer.toString(event.schemaVersion()));
        verify(mapper).published(eq(pending), any(Instant.class));
        assertThat(meterRegistry.counter("onecard_device_outbox_publish_successes_total").count()).isEqualTo(1);
    }

    @Test
    void schedulesRetryAndPreservesPendingStateWhenBrokerPublishFails() throws Exception {
        Pending pending = new Pending(event(DeviceEventType.CONSUMPTION), 0);
        when(mapper.pendingConsumption(eq(10), any(Instant.class))).thenReturn(List.of(pending));
        when(mapper.claim(eq(pending), any(Instant.class), eq(60))).thenReturn(true);
        doThrow(new IllegalStateException("broker offline")).when(producer).send(any(Message.class));
        when(mapper.failed(eq(pending), any(Instant.class), eq(1), eq("PENDING"), eq("IllegalStateException")))
                .thenReturn(true);

        relay(10).publishPending();

        verify(mapper).failed(eq(pending), any(Instant.class), eq(1), eq("PENDING"), eq("IllegalStateException"));
        assertThat(meterRegistry.get("onecard_device_outbox_publish_failures_total").counter().count()).isEqualTo(1);
        assertThat(meterRegistry.counter("onecard_device_outbox_retries_total").count()).isEqualTo(1);
        assertThat(meterRegistry.get("onecard_device_outbox_manual_review_total").counter().count()).isZero();
    }

    @Test
    void movesRetryExhaustedEventToManualReview() throws Exception {
        Pending pending = new Pending(event(DeviceEventType.ACCESS), 1);
        when(mapper.pendingBackground(eq(3), any(Instant.class))).thenReturn(List.of(pending));
        when(mapper.claim(eq(pending), any(Instant.class), eq(60))).thenReturn(true);
        doThrow(new IllegalStateException("broker offline")).when(producer).send(any(Message.class));
        when(mapper.failed(eq(pending), any(Instant.class), eq(2), eq("MANUAL_REVIEW"), eq("IllegalStateException")))
                .thenReturn(true);

        relay(2).publishBackgroundPending();

        verify(mapper).failed(eq(pending), any(Instant.class), eq(2), eq("MANUAL_REVIEW"), eq("IllegalStateException"));
        assertThat(meterRegistry.get("onecard_device_outbox_publish_failures_total").counter().count()).isEqualTo(1);
        assertThat(meterRegistry.counter("onecard_device_outbox_retries_total").count()).isZero();
        assertThat(meterRegistry.get("onecard_device_outbox_manual_review_total").counter().count()).isEqualTo(1);
    }

    @Test
    void pollsConsumptionAndBackgroundEventsThroughSeparateBatches() throws Exception {
        Pending consumption = new Pending(event(DeviceEventType.CONSUMPTION), 0);
        Pending access = new Pending(event(DeviceEventType.ACCESS), 0);
        when(mapper.pendingConsumption(eq(10), any(Instant.class))).thenReturn(List.of(consumption));
        when(mapper.pendingBackground(eq(3), any(Instant.class))).thenReturn(List.of(access));
        when(mapper.claim(any(Pending.class), any(Instant.class), eq(60))).thenReturn(true);
        when(mapper.published(any(Pending.class), any(Instant.class))).thenReturn(true);
        SendResult sendResult = mock(SendResult.class);
        when(sendResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(producer.send(any(Message.class))).thenReturn(sendResult);
        DeviceOutboxRelay relay = relay(10, 3);

        relay.publishPending();
        relay.publishBackgroundPending();

        verify(mapper).pendingConsumption(eq(10), any(Instant.class));
        verify(mapper).pendingBackground(eq(3), any(Instant.class));
        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(producer, times(2)).send(sent.capture());
        assertThat(sent.getAllValues()).extracting(Message::getTopic)
                .containsExactly("device-consumption", "device-access");
    }

    @Test
    void pollsCommandAndDeviceStateSignalsOnIndependentChannels() throws Exception {
        Pending command = new Pending(signal(DeviceOutboxType.DEVICE_COMMAND), 0);
        Pending state = new Pending(signal(DeviceOutboxType.DEVICE_STATE), 0);
        when(mapper.pendingCommands(eq(3), any(Instant.class))).thenReturn(List.of(command));
        when(mapper.pendingDeviceState(eq(3), any(Instant.class))).thenReturn(List.of(state));
        when(mapper.claim(any(Pending.class), any(Instant.class), eq(60))).thenReturn(true);
        when(mapper.published(any(Pending.class), any(Instant.class))).thenReturn(true);
        SendResult sendResult = mock(SendResult.class);
        when(sendResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(producer.send(any(Message.class))).thenReturn(sendResult);
        DeviceOutboxRelay relay = relay(10, 3);

        relay.publishPendingCommands();
        relay.publishPendingDeviceState();

        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(producer, times(2)).send(sent.capture());
        assertThat(sent.getAllValues()).extracting(Message::getTopic)
                .containsExactly("onecard-device-command", "onecard-device-state");
        verify(mapper).pendingCommands(eq(3), any(Instant.class));
        verify(mapper).pendingDeviceState(eq(3), any(Instant.class));
    }

    @Test
    void schedulesConsumptionAndBackgroundBatchesOnSeparateSchedulers() throws Exception {
        Scheduled consumptionSchedule = DeviceOutboxRelay.class.getMethod("publishPending")
                .getAnnotation(Scheduled.class);
        Scheduled backgroundSchedule = DeviceOutboxRelay.class.getMethod("publishBackgroundPending")
                .getAnnotation(Scheduled.class);
        Scheduled commandSchedule = DeviceOutboxRelay.class.getMethod("publishPendingCommands")
                .getAnnotation(Scheduled.class);
        Scheduled stateSchedule = DeviceOutboxRelay.class.getMethod("publishPendingDeviceState")
                .getAnnotation(Scheduled.class);

        assertThat(consumptionSchedule.scheduler()).isEqualTo("deviceConsumptionOutboxScheduler");
        assertThat(backgroundSchedule.scheduler()).isEqualTo("deviceBackgroundOutboxScheduler");
        assertThat(commandSchedule.scheduler()).isEqualTo("deviceCommandOutboxScheduler");
        assertThat(stateSchedule.scheduler()).isEqualTo("deviceStateOutboxScheduler");
    }

    @Test
    void publishesConsumptionWhileBackgroundBrokerSendIsBlocked() throws Exception {
        Pending consumption = new Pending(event(DeviceEventType.CONSUMPTION), 0);
        Pending background = new Pending(event(DeviceEventType.ACCESS), 0);
        when(mapper.pendingConsumption(eq(10), any(Instant.class))).thenReturn(List.of(consumption));
        when(mapper.pendingBackground(eq(3), any(Instant.class))).thenReturn(List.of(background));
        when(mapper.claim(any(Pending.class), any(Instant.class), eq(60))).thenReturn(true);
        when(mapper.published(any(Pending.class), any(Instant.class))).thenReturn(true);
        SendResult sendResult = mock(SendResult.class);
        when(sendResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        CountDownLatch backgroundStarted = new CountDownLatch(1);
        CountDownLatch releaseBackground = new CountDownLatch(1);
        CountDownLatch consumptionSent = new CountDownLatch(1);
        doAnswer(invocation -> {
            Message message = invocation.getArgument(0);
            if ("device-access".equals(message.getTopic())) {
                backgroundStarted.countDown();
                if (!releaseBackground.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Background broker send was not released");
                }
            } else {
                consumptionSent.countDown();
            }
            return sendResult;
        }).when(producer).send(any(Message.class));
        DeviceOutboxRelay relay = relay(10, 3);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            var backgroundTask = executor.submit(relay::publishBackgroundPending);
            assertThat(backgroundStarted.await(5, TimeUnit.SECONDS)).isTrue();

            var consumptionTask = executor.submit(relay::publishPending);
            assertThat(consumptionSent.await(2, TimeUnit.SECONDS)).isTrue();

            releaseBackground.countDown();
            backgroundTask.get(5, TimeUnit.SECONDS);
            consumptionTask.get(5, TimeUnit.SECONDS);
            verify(mapper).published(eq(consumption), any(Instant.class));
            verify(mapper).published(eq(background), any(Instant.class));
        } finally {
            releaseBackground.countDown();
            executor.shutdownNow();
        }
    }

    private DeviceOutboxRelay relay(int manualReviewAfter) {
        return new DeviceOutboxRelay(mapper, producer, "device-consumption", "device-access",
                "device-verification", 10, 3, manualReviewAfter, 100, 250, meterRegistry);
    }

    private DeviceOutboxRelay relay(int consumptionBatchSize, int backgroundBatchSize) {
        return new DeviceOutboxRelay(mapper, producer, "device-consumption", "device-access",
                "device-verification", consumptionBatchSize, backgroundBatchSize, 20, 100, 250, meterRegistry);
    }

    private static void publish(DeviceOutboxRelay relay, DeviceEventType eventType) {
        if (eventType == DeviceEventType.CONSUMPTION) {
            relay.publishPending();
        } else {
            relay.publishBackgroundPending();
        }
    }

    private static DeviceOutboxEvent event(DeviceEventType eventType) {
        return new DeviceOutboxEvent(UUID.randomUUID(), "school-a", "terminal-a", UUID.randomUUID(), 7,
                eventType, 1, "{\"value\":\"synthetic\"}", NOW);
    }

    private static DeviceOutboxEvent signal(DeviceOutboxType eventType) {
        return new DeviceOutboxEvent(UUID.randomUUID(), "school-a", "terminal-a", UUID.randomUUID(), 0,
                eventType, 1, "{\"signalType\":\"synthetic\"}", NOW);
    }

    private static String topic(DeviceEventType eventType) {
        return switch (eventType) {
            case CONSUMPTION -> "device-consumption";
            case ACCESS -> "device-access";
            case VERIFICATION -> "device-verification";
        };
    }
}
