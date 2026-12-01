package com.onecard.transaction.config;

import com.onecard.common.messaging.RocketMqClientSecurity;
import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import com.onecard.transaction.service.DeviceConsumptionMessageListener;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.transaction.device-consumer.enabled", havingValue = "true")
public class DeviceConsumptionConsumerConfiguration {

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQPushConsumer deviceConsumptionConsumer(DeviceConsumptionEventHandler handler,
            @Value("${onecard.transaction.device-consumer.namesrv-addr}") String namesrv,
            @Value("${onecard.transaction.device-consumer.consumer-group:onecard-transaction-device-consumption}") String group,
            @Value("${onecard.transaction.device-consumer.topic:onecard-device-consumption}") String topic,
            @Value("${onecard.messaging.rocketmq.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.messaging.rocketmq.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.messaging.rocketmq.tls-config-file:/run/secrets/rocketmq/client-tls.properties}") String tlsConfigFile,
            @Value("${onecard.transaction.device-consumer.max-reconsume-times:16}") int maxReconsumeTimes)
            throws MQClientException {
        if (maxReconsumeTimes < 1 || maxReconsumeTimes > 100) {
            throw new IllegalArgumentException("Device consumption retry limit must be between 1 and 100");
        }
        var hook = RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile));
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(group, hook);
        RocketMqClientSecurity.enableMutualTls(consumer, Path.of(tlsConfigFile));
        consumer.setNamesrvAddr(namesrv);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeThreadMin(1);
        consumer.setConsumeThreadMax(8);
        consumer.setPullThresholdForQueue(64);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setMaxReconsumeTimes(maxReconsumeTimes);
        consumer.subscribe(topic, "CONSUMPTION");
        consumer.registerMessageListener(new DeviceConsumptionMessageListener(handler));
        return consumer;
    }
}
