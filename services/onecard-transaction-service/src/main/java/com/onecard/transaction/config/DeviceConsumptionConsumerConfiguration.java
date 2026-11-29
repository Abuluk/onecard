package com.onecard.transaction.config;

import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import com.onecard.transaction.service.DeviceConsumptionMessageListener;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.transaction.device-consumer.enabled", havingValue = "true")
public class DeviceConsumptionConsumerConfiguration {

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQPushConsumer deviceConsumptionConsumer(DeviceConsumptionEventHandler handler,
            @Value("${onecard.transaction.device-consumer.namesrv-addr}") String namesrv,
            @Value("${onecard.transaction.device-consumer.consumer-group:onecard-transaction-device-consumption}") String group,
            @Value("${onecard.transaction.device-consumer.topic:onecard-device-consumption}") String topic)
            throws MQClientException {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group);
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(Integer.MAX_VALUE);
        consumer.subscribe(topic, "CONSUMPTION");
        consumer.registerMessageListener(new DeviceConsumptionMessageListener(handler));
        return consumer;
    }
}
