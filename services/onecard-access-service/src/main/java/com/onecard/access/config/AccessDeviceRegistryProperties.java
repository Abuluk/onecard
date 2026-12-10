package com.onecard.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

@ConfigurationProperties(prefix = "onecard.access.device-registry")
public class AccessDeviceRegistryProperties {

    private Map<String, String> clientRegistrationByTenant = Map.of();

    public Map<String, String> getClientRegistrationByTenant() {
        return clientRegistrationByTenant;
    }

    public void setClientRegistrationByTenant(Map<String, String> clientRegistrationByTenant) {
        this.clientRegistrationByTenant = clientRegistrationByTenant == null
                ? Map.of() : Map.copyOf(clientRegistrationByTenant);
    }

    public String requireClientRegistration(String tenantId) {
        String registrationId = clientRegistrationByTenant.get(tenantId);
        if (registrationId == null || registrationId.isBlank()) {
            throw new IllegalStateException("No device service credential is configured for the requested tenant");
        }
        return registrationId;
    }
}
