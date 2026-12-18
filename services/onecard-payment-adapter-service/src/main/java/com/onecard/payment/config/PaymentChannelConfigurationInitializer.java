package com.onecard.payment.config;

import com.onecard.payment.service.PaymentChannelConfigurationService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "onecard.payment.db.enabled", havingValue = "true")
public class PaymentChannelConfigurationInitializer implements ApplicationRunner {
    private final PaymentChannelConfigurationService configuration;

    public PaymentChannelConfigurationInitializer(PaymentChannelConfigurationService configuration) {
        this.configuration = configuration;
    }

    @Override
    public void run(ApplicationArguments args) {
        configuration.refreshRegistry();
    }

    @Scheduled(fixedDelayString = "${onecard.payment.channel-management.refresh-delay-ms:5000}")
    public void refreshPersistedConfiguration() {
        configuration.refreshRegistry();
    }
}
