package com.onecard.device.config;

import com.onecard.device.service.DeviceOutboxRelay;
import com.onecard.common.messaging.RocketMqClientSecurity;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.device.outbox.enabled", havingValue = "true")
public class DeviceOutboxConfiguration {

    @Bean(name = "deviceConsumptionOutboxScheduler")
    ThreadPoolTaskScheduler deviceConsumptionOutboxScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("device-outbox-consumption-");
        return scheduler;
    }

    @Bean(name = "deviceBackgroundOutboxScheduler")
    ThreadPoolTaskScheduler deviceBackgroundOutboxScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("device-outbox-background-");
        return scheduler;
    }

    @Bean(name = "deviceStateOutboxScheduler")
    ThreadPoolTaskScheduler deviceStateOutboxScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("device-outbox-state-");
        return scheduler;
    }

    @Bean(name = "deviceCommandOutboxScheduler")
    ThreadPoolTaskScheduler deviceCommandOutboxScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("device-outbox-command-");
        return scheduler;
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQProducer deviceOutboxProducer(@Value("${onecard.device.outbox.namesrv-addr}") String namesrvAddr,
            @Value("${onecard.messaging.rocketmq.access-key-file:/run/secrets/rocketmq/access-key}") String accessKeyFile,
            @Value("${onecard.messaging.rocketmq.secret-key-file:/run/secrets/rocketmq/secret-key}") String secretKeyFile,
            @Value("${onecard.messaging.rocketmq.tls-config-file:/run/secrets/rocketmq/client-tls.properties}") String tlsConfigFile) {
        var hook = RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile));
        DefaultMQProducer producer = new DefaultMQProducer("onecard-device-outbox", hook);
        RocketMqClientSecurity.enableMutualTls(producer, Path.of(tlsConfigFile));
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
            @Value("${onecard.device.outbox.state-topic:onecard-device-state}") String deviceStateTopic,
            @Value("${onecard.device.outbox.command-topic:onecard-device-command}") String commandTopic,
            @Value("${onecard.device.outbox.batch-size:100}") int consumptionBatchSize,
            @Value("${onecard.device.outbox.background-batch-size:25}") int backgroundBatchSize,
            @Value("${onecard.device.outbox.state-batch-size:25}") int stateBatchSize,
            @Value("${onecard.device.outbox.command-batch-size:25}") int commandBatchSize,
            @Value("${onecard.device.outbox.manual-review-after:20}") int manualReviewAfter,
            @Value("${onecard.device.outbox.poll-delay-ms:100}") long consumptionPollDelayMs,
            @Value("${onecard.device.outbox.background-poll-delay-ms:250}") long backgroundPollDelayMs,
            @Value("${onecard.device.outbox.state-poll-delay-ms:250}") long statePollDelayMs,
            @Value("${onecard.device.outbox.command-poll-delay-ms:100}") long commandPollDelayMs,
            MeterRegistry meterRegistry) {
        return new DeviceOutboxRelay(mapper, producer, consumptionTopic, accessTopic, verificationTopic,
                deviceStateTopic, commandTopic, consumptionBatchSize, backgroundBatchSize, stateBatchSize,
                commandBatchSize, manualReviewAfter, consumptionPollDelayMs, backgroundPollDelayMs,
                statePollDelayMs, commandPollDelayMs, meterRegistry);
    }
}
