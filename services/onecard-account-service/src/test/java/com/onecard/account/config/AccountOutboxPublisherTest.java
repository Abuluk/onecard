package com.onecard.account.config;

import com.onecard.account.service.AccountEventPublisher;
import com.onecard.account.entity.AccountOutboxEvent;
import com.onecard.common.security.SignedEvent;

import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

class AccountOutboxPublisherTest {

    @Test
    void acceptsOnlyConfirmedBrokerSendStatus() throws Exception {
        var producer = mock(DefaultMQProducer.class);
        var result = mock(SendResult.class);
        when(producer.send(any(Message.class))).thenReturn(result);
        var publisher = new AccountOutboxConfiguration().accountEventPublisher(producer,
                JsonMapper.builder().build(), "account-events", "");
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

    @Test
    void reviewEventsRequireSigningAndBindTheBrokerMetadata() throws Exception {
        var keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var producer = mock(DefaultMQProducer.class);
        var result = mock(SendResult.class);
        when(result.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(producer.send(any(Message.class))).thenReturn(result);
        var event = new AccountOutboxEvent("event-1", "review-1", "RESERVATION_REVIEW_APPROVED", 1,
                "RESERVATION", "reservation-1", "{}", Instant.now());
        var invalid = new AccountOutboxConfiguration().accountEventPublisher(producer, JsonMapper.builder().build(),
                "account-events", "");
        assertThatThrownBy(() -> invalid.publish(event)).isInstanceOf(IllegalArgumentException.class);
        var publisher = new AccountOutboxConfiguration().accountEventPublisher(producer, JsonMapper.builder().build(),
                "account-events", Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()));
        publisher.publish(event);
        var captured = org.mockito.ArgumentCaptor.forClass(Message.class);
        verify(producer).send(captured.capture());
        var message = captured.getValue();
        assertThat(SignedEvent.verify(keyPair.getPublic(), message.getTopic(), message.getTags(), message.getKeys(),
                message.getBody(), message.getUserProperty(SignedEvent.SIGNATURE_PROPERTY))).isTrue();
    }
}
