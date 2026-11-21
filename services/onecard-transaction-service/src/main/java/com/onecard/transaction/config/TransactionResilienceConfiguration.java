package com.onecard.transaction.config;

import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import java.time.Duration;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4jBulkheadConfigurationBuilder;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4jBulkheadProvider;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.cloud.openfeign.CircuitBreakerNameResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class TransactionResilienceConfiguration {

    @Bean
    CircuitBreakerNameResolver downstreamCircuitBreakerNameResolver() {
        return (feignClientName, target, method) -> feignClientName;
    }

    @Bean
    Customizer<Resilience4JCircuitBreakerFactory> transactionCircuitBreakerDefaults() {
        return factory -> factory.configureDefault(id -> {
            var circuit = CircuitBreakerConfig.custom()
                    .failureRateThreshold(50)
                    .slidingWindowSize(10)
                    .minimumNumberOfCalls(5)
                    .waitDurationInOpenState(Duration.ofSeconds(2))
                    .permittedNumberOfCallsInHalfOpenState(2);
            // A missing debit command is a valid query result before idempotent submission.
            if ("onecard-account-service".equals(id)) {
                circuit.ignoreExceptions(io.github.resilience4j.bulkhead.BulkheadFullException.class,
                        feign.FeignException.NotFound.class);
            } else {
                // Local admission failures must not open an otherwise healthy downstream circuit.
                circuit.ignoreExceptions(io.github.resilience4j.bulkhead.BulkheadFullException.class);
            }
            return new Resilience4JConfigBuilder(id).circuitBreakerConfig(circuit.build())
                    .timeLimiterConfig(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(5)).build())
                    .build();
        });
    }

    @Bean
    Customizer<Resilience4jBulkheadProvider> transactionBulkheadDefaults() {
        return provider -> provider.configureDefault(id -> new Resilience4jBulkheadConfigurationBuilder()
                .bulkheadConfig(BulkheadConfig.custom()
                        .maxConcurrentCalls(32)
                        .maxWaitDuration(Duration.ZERO)
                        .build())
                .build());
    }
}
