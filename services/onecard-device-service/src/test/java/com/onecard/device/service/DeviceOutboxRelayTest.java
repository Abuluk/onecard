package com.onecard.device.service;

import com.onecard.device.api.dto.DeviceEventType;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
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
        when(mapper.pending(eq(10), any(Instant.class))).thenReturn(List.of(pending));
        when(mapper.claim(eq(pending), any(Instant.class), eq(60))).thenReturn(true);
        SendResult sendResult = mock(SendResult.class);
        when(sendResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(producer.send(any(Message.class))).thenReturn(sendResult);
        when(mapper.published(eq(pending), any(Instant.class))).thenReturn(true);
        DeviceOutboxRelay relay = relay(10);

        relay.publishPending();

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
        when(mapper.pending(eq(10), any(Instant.class))).thenReturn(List.of(pending));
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
        when(mapper.pending(eq(10), any(Instant.class))).thenReturn(List.of(pending));
        when(mapper.claim(eq(pending), any(Instant.class), eq(60))).thenReturn(true);
        doThrow(new IllegalStateException("broker offline")).when(producer).send(any(Message.class));
        when(mapper.failed(eq(pending), any(Instant.class), eq(2), eq("MANUAL_REVIEW"), eq("IllegalStateException")))
                .thenReturn(true);

        relay(2).publishPending();

        verify(mapper).failed(eq(pending), any(Instant.class), eq(2), eq("MANUAL_REVIEW"), eq("IllegalStateException"));
        assertThat(meterRegistry.get("onecard_device_outbox_publish_failures_total").counter().count()).isEqualTo(1);
        assertThat(meterRegistry.counter("onecard_device_outbox_retries_total").count()).isZero();
        assertThat(meterRegistry.get("onecard_device_outbox_manual_review_total").counter().count()).isEqualTo(1);
    }

    private DeviceOutboxRelay relay(int manualReviewAfter) {
        return new DeviceOutboxRelay(mapper, producer, "device-consumption", "device-access",
                "device-verification", 10, manualReviewAfter, 100, meterRegistry);
    }

    private static DeviceOutboxEvent event(DeviceEventType eventType) {
        return new DeviceOutboxEvent(UUID.randomUUID(), "school-a", "terminal-a", UUID.randomUUID(), 7,
                eventType, 1, "{\"value\":\"synthetic\"}", NOW);
    }

    private static String topic(DeviceEventType eventType) {
        return switch (eventType) {
            case CONSUMPTION -> "device-consumption";
            case ACCESS -> "device-access";
            case VERIFICATION -> "device-verification";
        };
    }
}
