package com.onecard.transaction.config;

import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class DeviceConsumptionConsumerConfigurationTest {

    private static final String NETTY_ENDPOINT_VERIFICATION_PROPERTY =
            "io.netty.handler.ssl.defaultEndpointVerificationAlgorithm";

    @TempDir
    Path temporaryDirectory;

    private String previousEndpointVerification;

    @AfterEach
    void restoreEndpointVerification() {
        if (previousEndpointVerification == null) {
            System.clearProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY);
        } else {
            System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, previousEndpointVerification);
        }
    }

    @Test
    void configuresBoundedRetriesForTheDedicatedConsumptionTopic() throws Exception {
        Path[] securityFiles = securityFiles();
        previousEndpointVerification = System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, "NONE");
        var consumer = new DeviceConsumptionConsumerConfiguration().deviceConsumptionConsumer(
                mock(DeviceConsumptionEventHandler.class), "localhost:9876", "test-consumption-group",
                "test-consumption-topic", securityFiles[0].toString(), securityFiles[1].toString(),
                securityFiles[2].toString(), 3);

        assertThat(consumer.getConsumeFromWhere()).isEqualTo(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        assertThat(consumer.getConsumeMessageBatchMaxSize()).isEqualTo(1);
        assertThat(consumer.getConsumeThreadMin()).isEqualTo(1);
        assertThat(consumer.getConsumeThreadMax()).isEqualTo(8);
        assertThat(consumer.getPullThresholdForQueue()).isEqualTo(64);
        assertThat(consumer.getMaxReconsumeTimes()).isEqualTo(3);
        assertThat(consumer.getDefaultMQPushConsumerImpl().getSubscriptionInner()
                .get("test-consumption-topic").getSubString()).isEqualTo("CONSUMPTION");
    }

    @Test
    void rejectsAnUnboundedRetryConfiguration() throws Exception {
        Path[] securityFiles = securityFiles();
        previousEndpointVerification = System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, "NONE");

        assertThatThrownBy(() ->
                new DeviceConsumptionConsumerConfiguration().deviceConsumptionConsumer(
                        mock(DeviceConsumptionEventHandler.class), "localhost:9876", "test-consumption-group",
                        "test-consumption-topic", securityFiles[0].toString(), securityFiles[1].toString(),
                        securityFiles[2].toString(), Integer.MAX_VALUE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("retry limit");
    }

    private Path[] securityFiles() throws Exception {
        Path accessKey = Files.writeString(temporaryDirectory.resolve("access-key"), "test-access-key");
        Path secretKey = Files.writeString(temporaryDirectory.resolve("secret-key"), "test-secret-key");
        Path certificate = Files.writeString(temporaryDirectory.resolve("client.crt"), "certificate");
        Path privateKey = Files.writeString(temporaryDirectory.resolve("client.key"), "private-key");
        Path trust = Files.writeString(temporaryDirectory.resolve("ca.crt"), "ca");
        Properties tlsProperties = new Properties();
        tlsProperties.setProperty("tls.client.authServer", "true");
        tlsProperties.setProperty("tls.client.certPath", certificate.toString());
        tlsProperties.setProperty("tls.client.keyPath", privateKey.toString());
        tlsProperties.setProperty("tls.client.trustCertPath", trust.toString());
        Path tlsConfig = temporaryDirectory.resolve("tls.properties");
        try (var output = Files.newOutputStream(tlsConfig)) {
            tlsProperties.store(output, null);
        }
        return new Path[] {accessKey, secretKey, tlsConfig};
    }
}
