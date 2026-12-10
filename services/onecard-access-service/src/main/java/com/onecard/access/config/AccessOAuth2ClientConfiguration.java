package com.onecard.access.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

@Configuration
public class AccessOAuth2ClientConfiguration {

    @Bean
    OAuth2AuthorizedClientManager accessServiceClientManager(ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientService authorizedClientService) {
        var clientManager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations,
                authorizedClientService);
        clientManager.setAuthorizedClientProvider(
                OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        return clientManager;
    }
}
