package com.onecard.transaction.config;

import com.onecard.common.messaging.RocketMqClientSecurity;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"spring.flyway.enabled", "onecard.transaction.device-consumer.dlq-replay.enabled"},
        havingValue = "true")
public class DeviceConsumptionDlqReplayConfiguration {

    @Bean
    Clock deviceConsumptionDlqReplayClock() {
        return Clock.systemUTC();
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQProducer deviceConsumptionDlqReplayQueryClient(
            @Value("${onecard.transaction.device-consumer.dlq-replay.namesrv-addr}") String namesrv,
            @Value("${onecard.transaction.device-consumer.dlq-replay.producer-group:onecard-transaction-device-consumption-dlq-replay}") String group,
            @Value("${onecard.transaction.device-consumer.dlq-replay.access-key-file:/run/secrets/rocketmq/dlq-replay-access-key}") String accessKeyFile,
            @Value("${onecard.transaction.device-consumer.dlq-replay.secret-key-file:/run/secrets/rocketmq/dlq-replay-secret-key}") String secretKeyFile,
            @Value("${onecard.transaction.device-consumer.dlq-replay.tls-config-file:${onecard.messaging.rocketmq.tls-config-file:/run/secrets/rocketmq/client-tls.properties}}") String tlsConfigFile)
            throws MQClientException {
        var hook = RocketMqClientSecurity.createAclHook(Path.of(accessKeyFile), Path.of(secretKeyFile));
        DefaultMQProducer producer = new DefaultMQProducer(group, hook);
        RocketMqClientSecurity.enableMutualTls(producer, Path.of(tlsConfigFile));
        producer.setNamesrvAddr(namesrv);
        producer.setSendMsgTimeout(3000);
        return producer;
    }
}
