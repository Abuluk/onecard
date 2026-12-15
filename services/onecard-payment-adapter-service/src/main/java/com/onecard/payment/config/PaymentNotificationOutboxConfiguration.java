package com.onecard.payment.config;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.payment.mapper.PaymentNotificationOutboxMapper;
import com.onecard.payment.service.PaymentNotificationOutboxRelay;
import java.nio.file.Path;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.payment.notification.outbox.enabled", havingValue = "true")
public class PaymentNotificationOutboxConfiguration {
    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQProducer paymentNotificationProducer(
            @Value("${onecard.payment.notification.outbox.namesrv-addr}") String namesrv,
            @Value("${onecard.payment.notification.outbox.producer-group:onecard-payment-notification-outbox}") String group,
            @Value("${onecard.payment.notification.outbox.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.payment.notification.outbox.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.payment.notification.outbox.tls-config-file:/run/secrets/rocketmq/client-tls.properties}") String tlsFile) {
        DefaultMQProducer producer = new DefaultMQProducer(group,
                RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile)));
        RocketMqClientSecurity.enableMutualTls(producer, Path.of(tlsFile));
        producer.setNamesrvAddr(namesrv);
        return producer;
    }

    @Bean
    PaymentNotificationOutboxRelay paymentNotificationOutboxRelay(PaymentNotificationOutboxMapper mapper,
            DefaultMQProducer producer,
            @Value("${onecard.payment.notification.outbox.topic:onecard-notification-events}") String topic,
            @Value("${onecard.payment.notification.outbox.batch-size:100}") int batchSize,
            @Value("${onecard.payment.notification.outbox.manual-review-after:20}") int manualReviewAfter) {
        return new PaymentNotificationOutboxRelay(mapper, producer, topic, batchSize, manualReviewAfter);
    }
}
