package com.onecard.transaction.service;

import java.util.Optional;
import java.util.UUID;

public interface DeviceConsumptionDeadLetterReader {

    Optional<DeadLetterMessage> find(UUID messageId);

    record DeadLetterMessage(String brokerMessageId, String messageKey, String retryTopic, byte[] body) {

        public DeadLetterMessage {
            body = body.clone();
        }

        @Override
        public byte[] body() {
            return body.clone();
        }
    }
}
