package com.onecard.notification.config;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.notification.service.NotificationEventInboxService;
import com.onecard.notification.service.NotificationEventMessageListener;
import com.onecard.notification.config.NotificationMetrics;
import java.nio.file.Path;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"spring.flyway.enabled", "onecard.notification.consumer.enabled"},
        havingValue = "true")
public class NotificationEventConsumerConfiguration {
    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQPushConsumer notificationEventConsumer(NotificationEventInboxService inbox, JsonMapper json,
            NotificationMetrics metrics,
            @Value("${onecard.notification.consumer.namesrv-addr}") String namesrv,
            @Value("${onecard.notification.consumer.consumer-group}") String group,
            @Value("${onecard.notification.consumer.topic:onecard-notification-events}") String topic,
            @Value("${onecard.notification.consumer.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.notification.consumer.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.notification.consumer.tls-config-file:/run/onecard/rocketmq/client-tls.properties}") String tlsConfigFile,
            @Value("${onecard.notification.consumer.max-reconsume-times:16}") int maxReconsumeTimes)
            throws MQClientException {
        var hook = RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile));
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group, hook);
        RocketMqClientSecurity.enableMutualTls(consumer, Path.of(tlsConfigFile));
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(maxReconsumeTimes);
        consumer.subscribe(topic, "*");
        consumer.registerMessageListener(new NotificationEventMessageListener(json, inbox, metrics));
        return consumer;
    }
}
