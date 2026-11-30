package com.onecard.access.config;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.access.service.DeviceEventInboxService;
import com.onecard.access.service.DeviceEventMessageListener;
import com.onecard.device.api.dto.DeviceEventType;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
public class DeviceEventConsumerConfiguration {

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnProperty(name = {"spring.flyway.enabled",
            "onecard.access.device-event.access-consumer.enabled"}, havingValue = "true")
    DefaultMQPushConsumer deviceAccessEventConsumer(DeviceEventInboxService inboxService,
            @Value("${onecard.access.device-event.namesrv-addr}") String namesrv,
            @Value("${onecard.access.device-event.access-consumer.group}") String group,
            @Value("${onecard.access.device-event.access-consumer.topic}") String topic,
            @Value("${onecard.messaging.rocketmq.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.messaging.rocketmq.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.messaging.rocketmq.tls-config-file:/run/secrets/rocketmq/client-tls.properties}") String tlsConfigFile)
            throws MQClientException {
        return consumer(namesrv, group, topic, DeviceEventType.ACCESS, inboxService, accessKeyFile, secretKeyFile,
                tlsConfigFile);
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnProperty(name = {"spring.flyway.enabled",
            "onecard.access.device-event.verification-consumer.enabled"}, havingValue = "true")
    DefaultMQPushConsumer deviceVerificationEventConsumer(DeviceEventInboxService inboxService,
            @Value("${onecard.access.device-event.namesrv-addr}") String namesrv,
            @Value("${onecard.access.device-event.verification-consumer.group}") String group,
            @Value("${onecard.access.device-event.verification-consumer.topic}") String topic,
            @Value("${onecard.messaging.rocketmq.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.messaging.rocketmq.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.messaging.rocketmq.tls-config-file:/run/secrets/rocketmq/client-tls.properties}") String tlsConfigFile)
            throws MQClientException {
        return consumer(namesrv, group, topic, DeviceEventType.VERIFICATION, inboxService, accessKeyFile, secretKeyFile,
                tlsConfigFile);
    }

    private static DefaultMQPushConsumer consumer(String namesrv, String group, String topic,
            DeviceEventType eventType, DeviceEventInboxService inboxService, String accessKeyFile, String secretKeyFile,
            String tlsConfigFile) throws MQClientException {
        var hook = RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile));
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group, hook);
        RocketMqClientSecurity.enableMutualTls(consumer, Path.of(tlsConfigFile));
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(16);
        consumer.subscribe(topic, eventType.name());
        consumer.registerMessageListener(new DeviceEventMessageListener(inboxService, eventType));
        return consumer;
    }
}
