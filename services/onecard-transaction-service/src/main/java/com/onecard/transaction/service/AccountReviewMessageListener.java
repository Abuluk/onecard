package com.onecard.transaction.service;

import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AccountReviewMessageListener implements MessageListenerConcurrently {
    private static final Logger LOG = LoggerFactory.getLogger(AccountReviewMessageListener.class);
    private final AccountReviewEventHandler handler;

    public AccountReviewMessageListener(AccountReviewEventHandler handler) {
        this.handler = handler;
    }

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(List<MessageExt> messages, ConsumeConcurrentlyContext context) {
        if (messages.size() != 1) return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        try {
            handler.handle(messages.getFirst().getBody());
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (RuntimeException exception) {
            RuntimeException sanitized = new RuntimeException("Account review event processing failed");
            sanitized.setStackTrace(exception.getStackTrace());
            LOG.warn("Account review event processing failed, exceptionType={}", exception.getClass().getName(), sanitized);
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }
}
