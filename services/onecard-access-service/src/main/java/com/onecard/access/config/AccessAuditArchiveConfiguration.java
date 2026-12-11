package com.onecard.access.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;

import java.net.URI;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AccessAuditArchiveProperties.class)
public class AccessAuditArchiveConfiguration {

    @Bean
    S3Client accessAuditArchiveS3Client(AccessAuditArchiveProperties properties) {
        S3ClientBuilder builder = S3Client.builder().region(Region.of(properties.region()));
        AwsCredentialsProvider credentialsProvider = credentialsProvider(properties);
        builder.credentialsProvider(credentialsProvider);
        if (properties.endpoint() != null && !properties.endpoint().isBlank()) {
            builder.endpointOverride(URI.create(properties.endpoint()));
            builder.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
        }
        return builder.build();
    }

    private AwsCredentialsProvider credentialsProvider(AccessAuditArchiveProperties properties) {
        boolean accessKeyConfigured = properties.accessKey() != null && !properties.accessKey().isBlank();
        boolean secretKeyConfigured = properties.secretKey() != null && !properties.secretKey().isBlank();
        if (accessKeyConfigured != secretKeyConfigured) {
            throw new IllegalStateException("Both S3 access key and secret key must be configured together");
        }
        if (!accessKeyConfigured) return DefaultCredentialsProvider.create();
        return StaticCredentialsProvider.create(AwsBasicCredentials.create(properties.accessKey(),
                properties.secretKey()));
    }
}
