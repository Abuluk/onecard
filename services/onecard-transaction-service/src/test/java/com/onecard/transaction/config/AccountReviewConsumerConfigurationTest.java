package com.onecard.transaction.config;

import com.onecard.transaction.service.AccountReviewEventHandler;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AccountReviewConsumerConfigurationTest {
    private static final String NETTY_ENDPOINT_VERIFICATION_PROPERTY =
            "io.netty.handler.ssl.defaultEndpointVerificationAlgorithm";

    @TempDir
    Path temporaryDirectory;

    private String previousEndpointVerification;

    @BeforeEach
    void configureRocketMqTlsCompatibility() {
        previousEndpointVerification = System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, "NONE");
    }

    @AfterEach
    void restoreRocketMqTlsCompatibility() {
        if (previousEndpointVerification == null) {
            System.clearProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY);
        } else {
            System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, previousEndpointVerification);
        }
    }

    @Test
    void startsAtTheFirstAvailableMessageAndRetainsFailedEventsForRetry() throws Exception {
        Path[] securityFiles = securityFiles();
        var consumer = new AccountReviewConsumerConfiguration().accountReviewConsumer(
                mock(AccountReviewEventHandler.class), "localhost:9876", "test-review-group", "test-account-events",
                Base64.getEncoder().encodeToString(KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPublic().getEncoded()),
                securityFiles[0].toString(), securityFiles[1].toString(), securityFiles[2].toString());
        assertThat(consumer.getConsumeFromWhere()).isEqualTo(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        assertThat(consumer.isUseTLS()).isTrue();
        assertThat(consumer.getConsumeMessageBatchMaxSize()).isEqualTo(1);
        assertThat(consumer.getMaxReconsumeTimes()).isEqualTo(Integer.MAX_VALUE);
        assertThat(consumer.getDefaultMQPushConsumerImpl().getSubscriptionInner().get("test-account-events").getSubString())
                .isEqualTo("RESERVATION_REVIEW_APPROVED || RESERVATION_REVIEW_REJECTED || RESERVATION_REVIEW_COMPENSATED");
    }

    @Test
    void refusesToCreateAConsumerWithoutAValidVerificationKey() throws Exception {
        Path[] securityFiles = securityFiles();
        assertThatThrownBy(() -> new AccountReviewConsumerConfiguration().accountReviewConsumer(
                mock(AccountReviewEventHandler.class), "localhost:9876", "group", "topic", "invalid",
                securityFiles[0].toString(), securityFiles[1].toString(), securityFiles[2].toString()))
                .isInstanceOf(IllegalArgumentException.class);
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
