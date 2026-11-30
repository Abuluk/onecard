package com.onecard.common.messaging;

import org.apache.rocketmq.acl.common.AclClientRPCHook;
import org.apache.rocketmq.acl.common.SessionCredentials;
import org.apache.rocketmq.client.ClientConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RocketMqClientSecurityTest {

    private static final String NETTY_ENDPOINT_VERIFICATION_PROPERTY =
            "io.netty.handler.ssl.defaultEndpointVerificationAlgorithm";

    @TempDir
    Path temporaryDirectory;

    @Test
    void createsAclHookFromSecretFiles() throws Exception {
        Path accessKey = write("access-key", "client-ak\n");
        Path secretKey = write("secret-key", "client-sk\n");

        var hook = RocketMqClientSecurity.createAclHook(accessKey, secretKey);

        assertThat(hook).isInstanceOf(AclClientRPCHook.class);
        SessionCredentials credentials = ((AclClientRPCHook) hook).getSessionCredentials();
        assertThat(credentials.getAccessKey()).isEqualTo("client-ak");
        assertThat(credentials.getSecretKey()).isEqualTo("client-sk");
    }

    @Test
    void rejectsMissingOrEmptyAclSecrets() {
        assertThatThrownBy(() -> RocketMqClientSecurity.createAclHook(
                temporaryDirectory.resolve("missing-ak"), temporaryDirectory.resolve("missing-sk")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void enablesMutualTlsAndStrictServerVerification() throws Exception {
        Path certificate = write("client.crt", "certificate");
        Path privateKey = write("client.key", "private-key");
        Path trust = write("ca.crt", "ca");
        Path tlsConfig = writeTlsConfig(certificate, privateKey, trust, true);
        ClientConfig clientConfig = new ClientConfig();

        String previous = System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, "NONE");
        try {
            RocketMqClientSecurity.enableMutualTls(clientConfig, tlsConfig);
            assertThat(clientConfig.isUseTLS()).isTrue();
        } finally {
            restoreProperty(previous);
        }
    }

    @Test
    void rejectsMutualTlsWhenNettyCompatibilitySettingIsMissing() throws Exception {
        Path certificate = write("client.crt", "certificate");
        Path privateKey = write("client.key", "private-key");
        Path trust = write("ca.crt", "ca");
        Path tlsConfig = writeTlsConfig(certificate, privateKey, trust, true);

        String previous = System.clearProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY);
        try {
            assertThatThrownBy(() -> RocketMqClientSecurity.enableMutualTls(new ClientConfig(), tlsConfig))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(NETTY_ENDPOINT_VERIFICATION_PROPERTY);
        } finally {
            restoreProperty(previous);
        }
    }

    @Test
    void rejectsTlsConfigThatDoesNotVerifyTheServer() throws Exception {
        Path certificate = write("client.crt", "certificate");
        Path privateKey = write("client.key", "private-key");
        Path trust = write("ca.crt", "ca");
        Path tlsConfig = writeTlsConfig(certificate, privateKey, trust, false);

        String previous = System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, "NONE");
        try {
            assertThatThrownBy(() -> RocketMqClientSecurity.enableMutualTls(new ClientConfig(), tlsConfig))
                    .isInstanceOf(IllegalStateException.class);
        } finally {
            restoreProperty(previous);
        }
    }

    private Path write(String name, String contents) throws Exception {
        Path file = temporaryDirectory.resolve(name);
        Files.writeString(file, contents);
        return file;
    }

    private Path writeTlsConfig(Path certificate, Path privateKey, Path trust, boolean authenticateServer)
            throws Exception {
        Properties properties = new Properties();
        properties.setProperty("tls.client.authServer", Boolean.toString(authenticateServer));
        properties.setProperty("tls.client.certPath", certificate.toString());
        properties.setProperty("tls.client.keyPath", privateKey.toString());
        properties.setProperty("tls.client.trustCertPath", trust.toString());
        Path tlsConfig = temporaryDirectory.resolve("tls-client.properties");
        try (var output = Files.newOutputStream(tlsConfig)) {
            properties.store(output, null);
        }
        return tlsConfig;
    }

    private void restoreProperty(String value) {
        if (value == null) {
            System.clearProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY);
        } else {
            System.setProperty(NETTY_ENDPOINT_VERIFICATION_PROPERTY, value);
        }
    }
}
