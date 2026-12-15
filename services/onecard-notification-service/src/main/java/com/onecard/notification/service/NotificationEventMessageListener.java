package com.onecard.notification.service;

import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.config.NotificationMetrics;
import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

public class NotificationEventMessageListener implements MessageListenerConcurrently {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationEventMessageListener.class);
    private final JsonMapper json;
    private final NotificationEventInboxService inbox;
    private final NotificationMetrics metrics;

    public NotificationEventMessageListener(JsonMapper json, NotificationEventInboxService inbox) {
        this(json, inbox, null);
    }

    public NotificationEventMessageListener(JsonMapper json, NotificationEventInboxService inbox,
            NotificationMetrics metrics) {
        this.json = json;
        this.inbox = inbox;
        this.metrics = metrics;
    }

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(List<MessageExt> messages, ConsumeConcurrentlyContext context) {
        if (messages.size() != 1) return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        MessageExt message = messages.getFirst();
        NotificationEventDTO event;
        try {
            event = json.readValue(message.getBody(), NotificationEventDTO.class);
        } catch (RuntimeException exception) {
            return rejectOrRetry(message, "INVALID_EVENT_JSON");
        }
        if (event == null) return rejectOrRetry(message, "INVALID_EVENT_JSON");
        if (event.eventId() == null || !event.eventId().equals(message.getKeys())) {
            return rejectOrRetry(message, "MESSAGE_KEY_MISMATCH");
        }
        try {
            inbox.accept(event);
            if (metrics != null) metrics.eventReceived(event.eventType().name(), "accepted");
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (IllegalArgumentException exception) {
            return rejectOrRetry(message, "INVALID_EVENT");
        } catch (RuntimeException exception) {
            logFailure(exception);
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }

    private ConsumeConcurrentlyStatus rejectOrRetry(MessageExt message, String reasonCode) {
        try {
            inbox.recordRejectedMessage(message.getMsgId(), message.getBody(), reasonCode);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (RuntimeException exception) {
            logFailure(exception);
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }

    private static void logFailure(RuntimeException exception) {
        RuntimeException sanitized = new RuntimeException("Notification event processing failed");
        sanitized.setStackTrace(exception.getStackTrace());
        LOG.warn("Notification event processing failed exceptionType={}", exception.getClass().getName(), sanitized);
    }
}
