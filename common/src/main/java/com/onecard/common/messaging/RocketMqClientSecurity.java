package com.onecard.common.messaging;

import org.apache.rocketmq.acl.common.AclClientRPCHook;
import org.apache.rocketmq.acl.common.SessionCredentials;
import org.apache.rocketmq.client.ClientConfig;
import org.apache.rocketmq.remoting.RPCHook;
import org.apache.rocketmq.remoting.netty.TlsSystemConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class RocketMqClientSecurity {

    private static final String NETTY_ENDPOINT_VERIFICATION_PROPERTY =
            "io.netty.handler.ssl.defaultEndpointVerificationAlgorithm";

    private RocketMqClientSecurity() {
    }

    public static RPCHook createAclHook(Path accessKeyFile, Path secretKeyFile) {
        String accessKey = readRequiredSecret(accessKeyFile, "RocketMQ access key");
        String secretKey = readRequiredSecret(secretKeyFile, "RocketMQ secret key");
        return new AclClientRPCHook(new SessionCredentials(accessKey, secretKey));
    }

    public static void enableMutualTls(ClientConfig clientConfig, Path tlsConfigFile) {
        if (clientConfig == null) {
            throw new IllegalStateException("RocketMQ client is required");
        }
        if (!"NONE".equalsIgnoreCase(System.getProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY))) {
            throw new IllegalStateException("RocketMQ TLS requires " + NETTY_ENDPOINT_VERIFICATION_PROPERTY
                    + "=NONE for the configured Netty client");
        }

        Path configPath = requireReadableFile(tlsConfigFile, "RocketMQ TLS config");
        Properties properties = loadProperties(configPath);
        if (!Boolean.parseBoolean(properties.getProperty("tls.client.authServer"))) {
            throw new IllegalStateException("RocketMQ TLS server verification must be enabled");
        }

        requireTlsFile(properties, "tls.client.certPath", configPath);
        requireTlsFile(properties, "tls.client.keyPath", configPath);
        requireTlsFile(properties, "tls.client.trustCertPath", configPath);

        String absoluteConfigPath = configPath.toString();
        System.setProperty(TlsSystemConfig.TLS_ENABLE, "true");
        System.setProperty(TlsSystemConfig.TLS_TEST_MODE_ENABLE, "false");
        System.setProperty(TlsSystemConfig.TLS_CONFIG_FILE, absoluteConfigPath);
        TlsSystemConfig.tlsEnable = true;
        TlsSystemConfig.tlsTestModeEnable = false;
        TlsSystemConfig.tlsConfigFile = absoluteConfigPath;
        clientConfig.setUseTLS(true);
    }

    private static String readRequiredSecret(Path path, String description) {
        Path secretFile = requireReadableFile(path, description);
        try {
            String secret = Files.readString(secretFile, StandardCharsets.UTF_8).trim();
            if (secret.isEmpty()) {
                throw new IllegalStateException(description + " is empty");
            }
            return secret;
        } catch (IOException exception) {
            throw new IllegalStateException(description + " cannot be read", exception);
        }
    }

    private static Path requireReadableFile(Path path, String description) {
        if (path == null || !Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new IllegalStateException(description + " file is missing or unreadable");
        }
        return path.toAbsolutePath().normalize();
    }

    private static Properties loadProperties(Path path) {
        Properties properties = new Properties();
        try (var input = Files.newInputStream(path)) {
            properties.load(input);
            return properties;
        } catch (IOException exception) {
            throw new IllegalStateException("RocketMQ TLS config cannot be read", exception);
        }
    }

    private static void requireTlsFile(Properties properties, String propertyName, Path configPath) {
        String configuredPath = properties.getProperty(propertyName);
        if (configuredPath == null || configuredPath.isBlank()) {
            throw new IllegalStateException("RocketMQ TLS client certificate configuration is incomplete");
        }

        Path filePath = Path.of(configuredPath.trim());
        if (!filePath.isAbsolute()) {
            filePath = configPath.getParent().resolve(filePath);
        }
        requireReadableFile(filePath, "RocketMQ TLS client certificate");
    }
}
