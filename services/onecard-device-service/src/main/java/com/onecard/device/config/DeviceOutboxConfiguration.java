package com.onecard.device.config;

import com.onecard.device.service.DeviceOutboxRelay;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.device.outbox.enabled", havingValue = "true")
public class DeviceOutboxConfiguration {

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQProducer deviceOutboxProducer(@Value("${onecard.device.outbox.namesrv-addr}") String namesrvAddr) {
        DefaultMQProducer producer = new DefaultMQProducer("onecard-device-outbox");
        producer.setNamesrvAddr(namesrvAddr);
        return producer;
    }

    @Bean
    DeviceOutboxRelay deviceOutboxRelay(
            com.onecard.device.mapper.DeviceOutboxMapper mapper,
            DefaultMQProducer producer,
            @Value("${onecard.device.outbox.consumption-topic:onecard-device-consumption}") String consumptionTopic,
            @Value("${onecard.device.outbox.access-topic:onecard-device-access}") String accessTopic,
            @Value("${onecard.device.outbox.verification-topic:onecard-device-verification}") String verificationTopic,
            @Value("${onecard.device.outbox.batch-size:100}") int batchSize,
            @Value("${onecard.device.outbox.manual-review-after:20}") int manualReviewAfter,
            @Value("${onecard.device.outbox.poll-delay-ms:100}") long pollDelayMs,
            MeterRegistry meterRegistry) {
        return new DeviceOutboxRelay(mapper, producer, consumptionTopic, accessTopic, verificationTopic, batchSize,
                manualReviewAfter, pollDelayMs, meterRegistry);
    }
}
