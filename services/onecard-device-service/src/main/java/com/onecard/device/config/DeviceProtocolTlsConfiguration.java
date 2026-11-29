package com.onecard.device.config;

import org.apache.catalina.connector.Connector;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Files;
import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "onecard.device.protocol.listener.enabled", havingValue = "true")
public class DeviceProtocolTlsConfiguration {

    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> deviceProtocolConnector(
            @Value("${onecard.device.protocol.listener.port:8090}") int port,
            @Value("${onecard.device.protocol.listener.key-store}") String keyStore,
            @Value("${onecard.device.protocol.listener.key-store-password}") String keyStorePassword,
            @Value("${onecard.device.protocol.listener.trust-store}") String trustStore,
            @Value("${onecard.device.protocol.listener.trust-store-password}") String trustStorePassword,
            @Value("${onecard.device.protocol.listener.store-type:PKCS12}") String storeType,
            @Value("${onecard.device.protocol.listener.key-alias:}") String keyAlias) {
        validate(port, keyStore, keyStorePassword, trustStore, trustStorePassword);
        return factory -> {
            Connector connector = new Connector("org.apache.coyote.http11.Http11NioProtocol");
            connector.setPort(port);
            connector.setScheme("https");
            connector.setSecure(true);
            connector.setProperty("SSLEnabled", "true");

            SSLHostConfig sslHostConfig = new SSLHostConfig();
            sslHostConfig.setProtocols("TLSv1.2+TLSv1.3");
            sslHostConfig.setCertificateVerification("required");
            sslHostConfig.setTruststoreFile(trustStore);
            sslHostConfig.setTruststorePassword(trustStorePassword);
            sslHostConfig.setTruststoreType(storeType);
            SSLHostConfigCertificate certificate = new SSLHostConfigCertificate(sslHostConfig,
                    SSLHostConfigCertificate.Type.RSA);
            certificate.setCertificateKeystoreFile(keyStore);
            certificate.setCertificateKeystorePassword(keyStorePassword);
            certificate.setCertificateKeystoreType(storeType);
            if (!keyAlias.isBlank()) certificate.setCertificateKeyAlias(keyAlias);
            sslHostConfig.addCertificate(certificate);
            connector.addSslHostConfig(sslHostConfig);
            factory.addAdditionalConnectors(connector);
        };
    }

    private static void validate(int port, String keyStore, String keyStorePassword, String trustStore,
            String trustStorePassword) {
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("Device TLS port is invalid");
        if (keyStore.isBlank() || trustStore.isBlank() || keyStorePassword.isBlank()
                || trustStorePassword.isBlank()) {
            throw new IllegalArgumentException("Device TLS key and trust stores must be configured");
        }
        if (!Files.isRegularFile(Path.of(keyStore)) || !Files.isRegularFile(Path.of(trustStore))) {
            throw new IllegalArgumentException("Device TLS key and trust stores must be readable files");
        }
    }
}
