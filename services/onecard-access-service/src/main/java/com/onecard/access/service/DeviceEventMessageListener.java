package com.onecard.access.service;

import com.onecard.device.api.dto.DeviceEventType;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class DeviceEventMessageListener implements MessageListenerConcurrently {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceEventMessageListener.class);

    private final DeviceEventInboxService inboxService;
    private final DeviceEventType eventType;

    public DeviceEventMessageListener(DeviceEventInboxService inboxService, DeviceEventType eventType) {
        this.inboxService = inboxService;
        this.eventType = eventType;
    }

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(List<MessageExt> messages,
            ConsumeConcurrentlyContext context) {
        if (messages.size() != 1) return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        MessageExt message = messages.getFirst();
        try {
            inboxService.accept(message.getBody(), eventType);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (RuntimeException exception) {
            LOGGER.warn("Device event intake failed type={} messageId={} errorType={}",
                    eventType, message.getKeys(), exception.getClass().getSimpleName());
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }
}
