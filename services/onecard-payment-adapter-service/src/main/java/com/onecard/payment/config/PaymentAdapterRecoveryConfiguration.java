package com.onecard.payment.config;

import com.onecard.payment.mapper.PaymentCreditMapper;
import com.onecard.payment.service.PaymentCreditRecoveryService;
import com.onecard.payment.service.PaymentCreditService;
import com.onecard.payment.service.PaymentIntentService;
import com.onecard.payment.service.PaymentRefundService;
import com.onecard.payment.service.PaymentRefundRecoveryService;
import com.onecard.payment.service.PaymentCallbackRecoveryService;
import com.onecard.payment.service.PaymentNotificationOutboxService;
import com.onecard.payment.mapper.PaymentCallbackMapper;
import com.onecard.payment.mapper.PaymentIntentMapper;
import com.onecard.payment.mapper.PaymentRefundMapper;
import com.onecard.account.api.AccountServiceClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "onecard.payment.recovery.enabled", havingValue = "true")
public class PaymentAdapterRecoveryConfiguration {
    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskExecutor paymentRecoveryExecutor(
            @Value("${onecard.payment.recovery.worker-count:8}") int poolSize) {
        if (poolSize < 1 || poolSize > 128) throw new IllegalArgumentException("Recovery worker count must be 1..128");
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(poolSize);
        executor.setMaxPoolSize(poolSize);
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("payment-credit-recovery-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }

    @Bean
    PaymentCreditRecoveryService paymentCreditRecoveryService(PaymentCreditMapper mapper,
            PaymentCreditService service, ThreadPoolTaskExecutor paymentRecoveryExecutor) {
        return new PaymentCreditRecoveryService(mapper, service, java.time.Clock.systemUTC(), paymentRecoveryExecutor);
    }

    @Bean
    PaymentCallbackRecoveryService paymentCallbackRecoveryService(PaymentCallbackMapper callbacks,
            PaymentIntentMapper payments, PaymentRefundMapper refunds, PaymentCreditService credits,
            PaymentIntentService paymentIntents, PaymentNotificationOutboxService notificationOutbox,
            AccountServiceClient account, PaymentCallbackMetrics metrics,
            PaymentBusinessMetrics businessMetrics) {
        return new PaymentCallbackRecoveryService(callbacks, payments, refunds, credits, paymentIntents,
                notificationOutbox, account, java.time.Clock.systemUTC(), metrics, businessMetrics);
    }

    @Bean
    PaymentRefundRecoveryService paymentRefundRecoveryService(PaymentRefundMapper refunds, PaymentRefundService service) {
        return new PaymentRefundRecoveryService(refunds, service, java.time.Clock.systemUTC());
    }
}
