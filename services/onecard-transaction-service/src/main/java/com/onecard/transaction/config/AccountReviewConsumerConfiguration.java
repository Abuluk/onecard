package com.onecard.transaction.config;

import com.onecard.transaction.service.AccountReviewEventHandler;
import com.onecard.transaction.service.AccountReviewMessageListener;
import com.onecard.common.security.SignedEvent;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.transaction.review-consumer.enabled", havingValue = "true")
public class AccountReviewConsumerConfiguration {
    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQPushConsumer accountReviewConsumer(AccountReviewEventHandler handler,
            @Value("${onecard.transaction.review-consumer.namesrv-addr}") String namesrv,
            @Value("${onecard.transaction.review-consumer.consumer-group}") String group,
            @Value("${onecard.transaction.review-consumer.topic:onecard-account-events}") String topic,
            @Value("${onecard.transaction.review-consumer.verification-public-key}") String publicKey)
            throws MQClientException {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group);
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(Integer.MAX_VALUE);
        consumer.subscribe(topic, "RESERVATION_REVIEW_APPROVED || RESERVATION_REVIEW_REJECTED || RESERVATION_REVIEW_COMPENSATED");
        consumer.registerMessageListener(new AccountReviewMessageListener(handler, SignedEvent.validatePublicKey(publicKey)));
        return consumer;
    }
}
