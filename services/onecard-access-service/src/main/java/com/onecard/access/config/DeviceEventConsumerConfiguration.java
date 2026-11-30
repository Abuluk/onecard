package com.onecard.access.config;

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

@Configuration(proxyBeanMethods = false)
public class DeviceEventConsumerConfiguration {

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnProperty(name = {"spring.flyway.enabled",
            "onecard.access.device-event.access-consumer.enabled"}, havingValue = "true")
    DefaultMQPushConsumer deviceAccessEventConsumer(DeviceEventInboxService inboxService,
            @Value("${onecard.access.device-event.namesrv-addr}") String namesrv,
            @Value("${onecard.access.device-event.access-consumer.group}") String group,
            @Value("${onecard.access.device-event.access-consumer.topic}") String topic) throws MQClientException {
        return consumer(namesrv, group, topic, DeviceEventType.ACCESS, inboxService);
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnProperty(name = {"spring.flyway.enabled",
            "onecard.access.device-event.verification-consumer.enabled"}, havingValue = "true")
    DefaultMQPushConsumer deviceVerificationEventConsumer(DeviceEventInboxService inboxService,
            @Value("${onecard.access.device-event.namesrv-addr}") String namesrv,
            @Value("${onecard.access.device-event.verification-consumer.group}") String group,
            @Value("${onecard.access.device-event.verification-consumer.topic}") String topic) throws MQClientException {
        return consumer(namesrv, group, topic, DeviceEventType.VERIFICATION, inboxService);
    }

    private static DefaultMQPushConsumer consumer(String namesrv, String group, String topic,
            DeviceEventType eventType, DeviceEventInboxService inboxService) throws MQClientException {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group);
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(16);
        consumer.subscribe(topic, eventType.name());
        consumer.registerMessageListener(new DeviceEventMessageListener(inboxService, eventType));
        return consumer;
    }
}
