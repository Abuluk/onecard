package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.onecard.notification.config.NotificationMetrics;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NotificationEventMessageListenerTest {
    private final NotificationEventInboxService inbox = mock(NotificationEventInboxService.class);
    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();
    private final PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    private final NotificationEventMessageListener listener = new NotificationEventMessageListener(json, inbox,
            new NotificationMetrics(registry));

    @Test
    void acknowledgesEventWhenBrokerKeyMatchesEventId() {
        when(inbox.accept(any())).thenReturn(NotificationEventInboxService.ProcessingResult.ACCEPTED);

        ConsumeConcurrentlyStatus status = listener.consumeMessage(List.of(message("event-1")), null);

        assertThat(status).isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);
        verify(inbox).accept(org.mockito.ArgumentMatchers.argThat(event -> "event-1".equals(event.eventId())));
        assertThat(registry.scrape()).contains(
                "onecard_notification_events_received_total{event_type=\"CONSUMPTION_RECEIPT\",result=\"ACCEPTED\"} 1.0");
    }

    @Test
    void recordsBrokerKeyMismatchAndAcknowledgesIt() {
        MessageExt message = message("other-event");

        assertThat(listener.consumeMessage(List.of(message), null))
                .isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);
        verify(inbox).recordRejectedMessage("broker-message-1", message.getBody(), "MESSAGE_KEY_MISMATCH");
    }

    @Test
    void quarantinesMalformedJsonAndAcknowledgesIt() {
        MessageExt message = message("event-1");
        message.setBody("not-json".getBytes(StandardCharsets.UTF_8));

        assertThat(listener.consumeMessage(List.of(message), null))
                .isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);
        verify(inbox).recordRejectedMessage("broker-message-1", message.getBody(), "INVALID_EVENT_JSON");
    }

    private MessageExt message(String key) {
        MessageExt message = new MessageExt();
        message.setMsgId("broker-message-1");
        message.setKeys(key);
        message.setBody(("""
                {"eventId":"event-1","schemaVersion":1,"eventType":"CONSUMPTION_RECEIPT",
                "tenantId":"tenant-a","aggregateType":"CONSUMPTION","aggregateId":"consume-1",
                "aggregateVersion":1,"occurredAt":"2026-12-14T05:59:00Z","traceId":"trace-1",
                "recipientRef":"recipient-1","templateCode":"consumption.receipt","channels":["SMS"],
                "payload":{"status":"COMPLETED"},"payloadDigest":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}
                """).getBytes(StandardCharsets.UTF_8));
        return message;
    }
}
