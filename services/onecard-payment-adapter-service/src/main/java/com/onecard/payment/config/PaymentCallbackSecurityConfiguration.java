package com.onecard.payment.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class PaymentCallbackSecurityConfiguration {
    @Bean
    @Order(-1)
    @ConditionalOnProperty(name = "onecard.payment.callback.enabled", havingValue = "true")
    SecurityFilterChain paymentCallbackSecurity(HttpSecurity http) throws Exception {
        return http.securityMatcher("/api/payment-adapter/channel/v1/*/callbacks")
                .csrf(AbstractHttpConfigurer::disable).formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable).logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.POST, "/api/payment-adapter/channel/v1/*/callbacks").permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
