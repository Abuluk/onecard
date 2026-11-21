package com.onecard.transaction.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionDevelopmentConfigurationTest {
    @Test
    void recoveryConfigurationKeepsAuthenticationAndFeignUnderSpring() throws Exception {
        var properties = new YamlPropertySourceLoader()
                .load("development", new ClassPathResource("application-dev.yml")).getFirst();
        assertThat(properties.getProperty("spring.config.import")).isNotNull();
        assertThat(properties.getProperty("spring.security.oauth2.client.registration.onecard-account-service.client-id"))
                .isEqualTo("${SERVICE_ACCOUNT_CLIENT_ID:onecard-transaction-to-account}");
        assertThat(properties.getProperty("spring.cloud.openfeign.client.config.default.read-timeout")).isEqualTo(3000);
        assertThat(properties.getProperty("onecard.transaction.recovery.worker-count"))
                .isEqualTo("${TRANSACTION_RECOVERY_WORKER_COUNT:8}");
    }
}
