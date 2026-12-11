package com.onecard.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "onecard.access.audit.archive")
public record AccessAuditArchiveProperties(boolean enabled, String endpoint, String region, String bucket,
        String accessKey, String secretKey) {
}
