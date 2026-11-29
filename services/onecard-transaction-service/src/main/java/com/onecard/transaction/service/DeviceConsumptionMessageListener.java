package com.onecard.transaction.service;

import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class DeviceConsumptionMessageListener implements MessageListenerConcurrently {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceConsumptionMessageListener.class);
    private final DeviceConsumptionEventHandler handler;

    public DeviceConsumptionMessageListener(DeviceConsumptionEventHandler handler) {
        this.handler = handler;
    }

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(List<MessageExt> messages, ConsumeConcurrentlyContext context) {
        if (messages.size() != 1) return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        try {
            handler.handle(messages.getFirst().getBody());
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (RuntimeException exception) {
            LOGGER.warn("Device consumption event processing failed messageId={} errorType={}",
                    messages.getFirst().getKeys(), exception.getClass().getSimpleName());
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }
}
