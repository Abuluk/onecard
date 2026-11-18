package com.onecard.account.config;

import com.onecard.account.service.AccountEventPublisher;
import com.onecard.account.service.AccountOutboxEvent;

import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccountOutboxPublisherTest {

    @Test
    void acceptsOnlyConfirmedBrokerSendStatus() throws Exception {
        var producer = mock(DefaultMQProducer.class);
        var result = mock(SendResult.class);
        when(producer.send(any(Message.class))).thenReturn(result);
        var publisher = new AccountOutboxConfiguration().accountEventPublisher(producer,
                JsonMapper.builder().build(), "account-events");
        var event = new AccountOutboxEvent("event-1", "operation-1", "FUNDS_CREDITED", 1,
                "ACCOUNT", "account-1", "{}", Instant.now());

        when(result.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        assertThatCode(() -> publisher.publish(event)).doesNotThrowAnyException();
        for (SendStatus status : SendStatus.values()) {
            if (status == SendStatus.SEND_OK) continue;
            when(result.getSendStatus()).thenReturn(status);
            assertThatThrownBy(() -> publisher.publish(event)).as(status.name())
                    .isInstanceOf(IllegalStateException.class);
        }
        when(producer.send(any(Message.class))).thenReturn(null);
        assertThatThrownBy(() -> publisher.publish(event)).isInstanceOf(IllegalStateException.class);
    }
}
