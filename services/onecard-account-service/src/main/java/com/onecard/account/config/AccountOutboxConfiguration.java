package com.onecard.account.config;

import com.onecard.account.service.AccountEventPublisher;
import com.onecard.account.service.AccountOutboxRelay;
import com.onecard.common.security.SignedEvent;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.outbox.enabled", havingValue = "true")
public class AccountOutboxConfiguration {

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQProducer accountOutboxProducer(@Value("${onecard.outbox.namesrv-addr}") String namesrvAddr) {
        DefaultMQProducer producer = new DefaultMQProducer("onecard-account-outbox");
        producer.setNamesrvAddr(namesrvAddr);
        return producer;
    }

    @Bean
    AccountEventPublisher accountEventPublisher(
            DefaultMQProducer producer,
            ObjectMapper objectMapper,
            @Value("${onecard.outbox.topic:onecard-account-events}") String topic,
            @Value("${onecard.outbox.review-signing-private-key:}") String reviewPrivateKey) {
        return event -> {
            String body = objectMapper.writeValueAsString(event);
            Message message = new Message(topic, event.eventType(), event.eventId(), body.getBytes(StandardCharsets.UTF_8));
            message.setKeys(event.eventId());
            if ("RESERVATION_REVIEW_APPROVED".equals(event.eventType())
                    || "RESERVATION_REVIEW_REJECTED".equals(event.eventType())
                    || "RESERVATION_REVIEW_COMPENSATED".equals(event.eventType())) {
                message.putUserProperty(SignedEvent.SIGNATURE_PROPERTY, SignedEvent.sign(reviewPrivateKey,
                        topic, event.eventType(), event.eventId(), message.getBody()));
            }
            var result = producer.send(message);
            if (result == null || result.getSendStatus() != SendStatus.SEND_OK) {
                throw new IllegalStateException("RocketMQ did not confirm the account event");
            }
        };
    }

    @Bean
    AccountOutboxRelay accountOutboxRelay(
            org.springframework.jdbc.core.JdbcTemplate jdbcTemplate,
            org.springframework.transaction.PlatformTransactionManager transactionManager,
            AccountEventPublisher publisher,
            @Value("${onecard.outbox.batch-size:100}") int batchSize,
            @Value("${onecard.outbox.manual-review-after}") int manualReviewAfter) {
        return new AccountOutboxRelay(jdbcTemplate, transactionManager, publisher, batchSize, manualReviewAfter);
    }
}
