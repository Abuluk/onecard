package com.onecard.transaction.service;

import com.onecard.common.security.SignedEvent;
import java.security.PublicKey;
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
    private final PublicKey publicKey;

    public AccountReviewMessageListener(AccountReviewEventHandler handler, PublicKey publicKey) {
        this.handler = handler;
        this.publicKey = publicKey;
    }

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(List<MessageExt> messages, ConsumeConcurrentlyContext context) {
        if (messages.size() != 1) return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        try {
            MessageExt message = messages.getFirst();
            if (!SignedEvent.verify(publicKey, message.getTopic(), message.getTags(), message.getKeys(),
                    message.getBody(), message.getUserProperty(SignedEvent.SIGNATURE_PROPERTY))) {
                throw new IllegalArgumentException("Invalid account review event signature");
            }
            handler.handle(message.getBody());
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (RuntimeException exception) {
            RuntimeException sanitized = new RuntimeException("Account review event processing failed");
            sanitized.setStackTrace(exception.getStackTrace());
            LOG.warn("Account review event processing failed, exceptionType={}", exception.getClass().getName(), sanitized);
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }
}
