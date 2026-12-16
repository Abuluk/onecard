package com.onecard.transaction.config;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.transaction.mapper.TransactionNotificationOutboxMapper;
import com.onecard.transaction.service.TransactionNotificationOutboxRelay;
import java.nio.file.Path;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.transaction.notification.outbox.enabled", havingValue = "true")
public class TransactionNotificationOutboxConfiguration {
    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQProducer transactionNotificationProducer(
            @Value("${onecard.transaction.notification.outbox.namesrv-addr}") String namesrv,
            @Value("${onecard.transaction.notification.outbox.producer-group:onecard-transaction-notification-outbox}") String group,
            @Value("${onecard.transaction.notification.outbox.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.transaction.notification.outbox.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.transaction.notification.outbox.tls-config-file:/run/secrets/rocketmq/client-tls.properties}") String tlsFile) {
        DefaultMQProducer producer = new DefaultMQProducer(group,
                RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile)));
        RocketMqClientSecurity.enableMutualTls(producer, Path.of(tlsFile));
        producer.setNamesrvAddr(namesrv);
        return producer;
    }

    @Bean
    TransactionNotificationOutboxRelay transactionNotificationOutboxRelay(TransactionNotificationOutboxMapper mapper,
            DefaultMQProducer producer,
            @Value("${onecard.transaction.notification.outbox.topic:onecard-notification-events}") String topic,
            @Value("${onecard.transaction.notification.outbox.batch-size:100}") int batchSize,
            @Value("${onecard.transaction.notification.outbox.manual-review-after:20}") int manualReviewAfter) {
        return new TransactionNotificationOutboxRelay(mapper, producer, topic, batchSize, manualReviewAfter);
    }
}
