package com.onecard.transaction.config;

import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.remoting.netty.TlsSystemConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.test.context.support.TestPropertySourceUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceConsumptionDlqReplayConfigurationTest {

    private static final String NETTY_ENDPOINT_VERIFICATION_PROPERTY =
            "io.netty.handler.ssl.defaultEndpointVerificationAlgorithm";

    @TempDir
    Path temporaryDirectory;

    @Test
    void replayProducerUsesItsDedicatedTlsConfiguration() throws Exception {
        Path accessKey = Files.writeString(temporaryDirectory.resolve("replay-access-key"), "test-access-key");
        Path secretKey = Files.writeString(temporaryDirectory.resolve("replay-secret-key"), "test-secret-key");
        Path transactionTlsConfig = tlsConfig("transaction", "transaction");
        Path replayTlsConfig = tlsConfig("replay", "replay");
        String previousEndpointVerification = System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, "NONE");
        String previousTlsConfig = System.getProperty(TlsSystemConfig.TLS_CONFIG_FILE);
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();

        try {
            TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
                    "spring.flyway.enabled=true",
                    "onecard.transaction.device-consumer.dlq-replay.enabled=true",
                    "onecard.transaction.device-consumer.dlq-replay.namesrv-addr=127.0.0.1:9876",
                    "onecard.transaction.device-consumer.dlq-replay.access-key-file=" + pathValue(accessKey),
                    "onecard.transaction.device-consumer.dlq-replay.secret-key-file=" + pathValue(secretKey),
                    "onecard.messaging.rocketmq.tls-config-file=" + pathValue(transactionTlsConfig),
                    "onecard.transaction.device-consumer.dlq-replay.tls-config-file=" + pathValue(replayTlsConfig));
            context.register(DeviceConsumptionDlqReplayConfiguration.class);
            context.addBeanFactoryPostProcessor(beanFactory -> {
                AbstractBeanDefinition beanDefinition = (AbstractBeanDefinition)
                        beanFactory.getBeanDefinition("deviceConsumptionDlqReplayQueryClient");
                beanDefinition.setInitMethodName(null);
            });
            context.refresh();

            DefaultMQProducer producer = context.getBean(DefaultMQProducer.class);
            assertThat(producer.isUseTLS()).isTrue();
            assertThat(System.getProperty(TlsSystemConfig.TLS_CONFIG_FILE))
                    .isEqualTo(replayTlsConfig.toAbsolutePath().toString());
        } finally {
            context.close();
            restoreSystemProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, previousEndpointVerification);
            restoreSystemProperty(TlsSystemConfig.TLS_CONFIG_FILE, previousTlsConfig);
        }
    }

    private Path tlsConfig(String identity, String certificateName) throws Exception {
        Path certificate = Files.writeString(temporaryDirectory.resolve(certificateName + ".crt"), "certificate");
        Path privateKey = Files.writeString(temporaryDirectory.resolve(certificateName + ".key"), "private-key");
        Path serverCa = Files.writeString(temporaryDirectory.resolve("server-ca.crt"), "server-ca");
        Properties properties = new Properties();
        properties.setProperty("tls.client.authServer", "true");
        properties.setProperty("tls.client.certPath", certificate.toString());
        properties.setProperty("tls.client.keyPath", privateKey.toString());
        properties.setProperty("tls.client.trustCertPath", serverCa.toString());
        Path tlsConfig = temporaryDirectory.resolve(identity + "-tls.properties");
        try (var output = Files.newOutputStream(tlsConfig)) {
            properties.store(output, null);
        }
        return tlsConfig;
    }

    private static String pathValue(Path path) {
        return path.toAbsolutePath().toString().replace("\\", "/");
    }

    private static void restoreSystemProperty(String propertyName, String previousValue) {
        if (previousValue == null) {
            System.clearProperty(propertyName);
        } else {
            System.setProperty(propertyName, previousValue);
        }
    }
}
