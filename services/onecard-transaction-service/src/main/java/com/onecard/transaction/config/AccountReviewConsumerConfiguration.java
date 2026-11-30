package com.onecard.transaction.config;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.common.security.SignedEvent;
import com.onecard.transaction.service.AccountReviewEventHandler;
import com.onecard.transaction.service.AccountReviewMessageListener;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.transaction.review-consumer.enabled", havingValue = "true")
public class AccountReviewConsumerConfiguration {
    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQPushConsumer accountReviewConsumer(AccountReviewEventHandler handler,
            @Value("${onecard.transaction.review-consumer.namesrv-addr}") String namesrv,
            @Value("${onecard.transaction.review-consumer.consumer-group}") String group,
            @Value("${onecard.transaction.review-consumer.topic:onecard-account-events}") String topic,
            @Value("${onecard.transaction.review-consumer.verification-public-key}") String publicKey,
            @Value("${onecard.messaging.rocketmq.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.messaging.rocketmq.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.messaging.rocketmq.tls-config-file:/run/secrets/rocketmq/client-tls.properties}") String tlsConfigFile)
            throws MQClientException {
        var hook = RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile));
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group, hook);
        RocketMqClientSecurity.enableMutualTls(consumer, Path.of(tlsConfigFile));
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(Integer.MAX_VALUE);
        consumer.subscribe(topic, "RESERVATION_REVIEW_APPROVED || RESERVATION_REVIEW_REJECTED || RESERVATION_REVIEW_COMPENSATED");
        consumer.registerMessageListener(new AccountReviewMessageListener(handler, SignedEvent.validatePublicKey(publicKey)));
        return consumer;
    }
}
