package com.onecard.device;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "onecard.device.protocol.enabled=true",
        "onecard.device.protocol.listener.enabled=true",
        "onecard.device.protocol.listener.store-type=PKCS12",
        "onecard.security.issuer-uri=http://issuer.test/realms/onecard-dev",
        "onecard.security.audience=onecard-device-service",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks"
})
@ActiveProfiles("test")
class DeviceProtocolTlsHandshakeTest {

    private static final char[] STORE_PASSWORD = "phase5-test-only".toCharArray();
    private static final TlsMaterial TLS = createTlsMaterial();

    private final JdbcTemplate jdbc;

    @Autowired
    DeviceProtocolTlsHandshakeTest(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @DynamicPropertySource
    static void tlsProperties(DynamicPropertyRegistry registry) {
        registry.add("onecard.device.protocol.listener.port", () -> TLS.port());
        registry.add("onecard.device.protocol.listener.key-store", () -> TLS.serverKeyStore().toString());
        registry.add("onecard.device.protocol.listener.key-store-password", () -> new String(STORE_PASSWORD));
        registry.add("onecard.device.protocol.listener.trust-store", () -> TLS.serverTrustStore().toString());
        registry.add("onecard.device.protocol.listener.trust-store-password", () -> new String(STORE_PASSWORD));
    }

    @BeforeAll
    static void verifyTlsMaterialWasGenerated() {
        assertThat(Files.isRegularFile(TLS.serverKeyStore())).isTrue();
        assertThat(Files.isRegularFile(TLS.serverTrustStore())).isTrue();
    }

    @AfterAll
    static void removeTlsMaterial() throws IOException {
        if (Files.exists(TLS.directory())) {
            try (var paths = Files.walk(TLS.directory())) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    @Test
    void acceptsSignedActivationOverMutualTlsAndRejectsAClientWithoutCertificate() throws Exception {
        X509Certificate deviceCertificate = TLS.deviceCertificate();
        String tenantId = "tls-school";
        String terminalId = "tls-terminal";
        String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(deviceCertificate.getEncoded()));
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, ?, ?, 'REGISTERED', ?, ?)",
                tenantId, terminalId, fingerprint, deviceCertificate.getSerialNumber().toString(16),
                java.sql.Timestamp.from(deviceCertificate.getNotAfter().toInstant()),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
        jdbc.update("INSERT INTO device_certificate (certificate_fingerprint, tenant_id, terminal_id, "
                        + "certificate_serial_number, certificate_not_after, lifecycle_status, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, 'CURRENT', ?, ?)",
                fingerprint, tenantId, terminalId, deviceCertificate.getSerialNumber().toString(16),
                java.sql.Timestamp.from(deviceCertificate.getNotAfter().toInstant()),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));

        String path = "/api/device/v1/tenants/" + tenantId + "/devices/" + terminalId + "/activation";
        UUID messageId = UUID.fromString("beaa42e1-a5f1-4570-89e6-06b99e2a1501");
        String body = "{\"messageId\":\"" + messageId + "\",\"localSeqNo\":1}";
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(
                java.security.SecureRandom.getInstanceStrong().generateSeed(16));
        String signature = sign(path, body, nonce, tenantId, terminalId, messageId, 1, TLS.devicePrivateKey(),
                deviceCertificate);
        HttpClient mutualTlsClient = HttpClient.newBuilder().sslContext(TLS.deviceClientContext()).build();
        HttpResponse<String> response = mutualTlsClient.send(HttpRequest.newBuilder(
                                URI.create("https://localhost:" + TLS.port() + path))
                        .header("Content-Type", "application/json")
                        .header("X-Device-Nonce", nonce)
                        .header("X-Device-Signature", signature)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"ACTIVE\"");
        assertThat(TLS.negotiatedProtocol(mutualTlsClient,
                URI.create("https://localhost:" + TLS.port() + "/actuator/health")))
                .isIn("TLSv1.2", "TLSv1.3");

        HttpClient clientWithoutCertificate = HttpClient.newBuilder().sslContext(TLS.serverTrustOnlyContext()).build();
        assertThatThrownBy(() -> clientWithoutCertificate.send(HttpRequest.newBuilder(
                        URI.create("https://localhost:" + TLS.port() + "/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString())).isInstanceOf(IOException.class);
    }

    private static String sign(String path, String body, String nonce, String tenantId, String terminalId,
            UUID messageId, long localSeqNo, PrivateKey privateKey, X509Certificate certificate) throws Exception {
        String bodyDigest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(body.getBytes(StandardCharsets.UTF_8)));
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .claim("method", "POST")
                .claim("path", path)
                .claim("tenantId", tenantId)
                .claim("terminalId", terminalId)
                .claim("messageId", messageId.toString())
                .claim("localSeqNo", localSeqNo)
                .claim("issuedAt", Instant.now().toString())
                .claim("nonce", nonce)
                .claim("bodyDigest", bodyDigest)
                .build();
        ECKey signingKey = new ECKey.Builder(Curve.P_256,
                (java.security.interfaces.ECPublicKey) certificate.getPublicKey()).privateKey(privateKey).build();
        SignedJWT signedJwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).build(), claims);
        signedJwt.sign(new ECDSASigner(signingKey));
        return signedJwt.serialize();
    }

    private static TlsMaterial createTlsMaterial() {
        try {
            Path directory = Files.createTempDirectory("onecard-device-mtls-");
            Path serverKeyStore = directory.resolve("server.p12");
            Path deviceKeyStore = directory.resolve("device.p12");
            Path serverTrustStore = directory.resolve("server-trust.p12");
            Path deviceTrustStore = directory.resolve("device-trust.p12");
            Path serverCertificate = directory.resolve("server.crt");
            Path deviceCertificate = directory.resolve("device.crt");

            runKeytool("-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
                    "-validity", "2", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
                    "-ext", "KU=digitalSignature,keyEncipherment", "-ext", "EKU=serverAuth",
                    "-storetype", "PKCS12", "-keystore", serverKeyStore.toString(),
                    "-storepass", new String(STORE_PASSWORD), "-keypass", new String(STORE_PASSWORD));
            runKeytool("-genkeypair", "-alias", "device", "-keyalg", "EC", "-groupname", "secp256r1",
                    "-validity", "2", "-dname", "CN=onecard-test-device", "-ext", "KU=digitalSignature",
                    "-ext", "EKU=clientAuth", "-storetype", "PKCS12", "-keystore", deviceKeyStore.toString(),
                    "-storepass", new String(STORE_PASSWORD), "-keypass", new String(STORE_PASSWORD));
            runKeytool("-exportcert", "-rfc", "-alias", "server", "-keystore", serverKeyStore.toString(),
                    "-storepass", new String(STORE_PASSWORD), "-file", serverCertificate.toString());
            runKeytool("-exportcert", "-rfc", "-alias", "device", "-keystore", deviceKeyStore.toString(),
                    "-storepass", new String(STORE_PASSWORD), "-file", deviceCertificate.toString());
            importCertificate(serverTrustStore, "server", serverCertificate);
            importCertificate(serverTrustStore, "device", deviceCertificate);
            importCertificate(deviceTrustStore, "server", serverCertificate);
            return new TlsMaterial(directory, serverKeyStore, deviceKeyStore, serverTrustStore, deviceTrustStore,
                    reservePort());
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create temporary device TLS test certificates", exception);
        }
    }

    private static void importCertificate(Path trustStore, String alias, Path certificate) throws IOException,
            InterruptedException {
        runKeytool("-importcert", "-noprompt", "-alias", alias, "-file", certificate.toString(),
                "-storetype", "PKCS12", "-keystore", trustStore.toString(),
                "-storepass", new String(STORE_PASSWORD));
    }

    private static void runKeytool(String... arguments) throws IOException, InterruptedException {
        Path executable = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "keytool.exe" : "keytool");
        java.util.ArrayList<String> command = new java.util.ArrayList<>();
        command.add(executable.toString());
        command.addAll(java.util.List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) throw new IllegalStateException("keytool failed: " + output);
    }

    private static int reservePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static SSLContext sslContext(Path keyStorePath, Path trustStorePath, boolean includeClientKey)
            throws Exception {
        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(trustStorePath)) {
            trustStore.load(input, STORE_PASSWORD);
        }
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trustStore);
        KeyManagerFactory keyManagers = null;
        if (includeClientKey) {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(keyStorePath)) {
                keyStore.load(input, STORE_PASSWORD);
            }
            keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagers.init(keyStore, STORE_PASSWORD);
        }
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keyManagers == null ? null : keyManagers.getKeyManagers(), trustManagers.getTrustManagers(), null);
        return context;
    }

    private record TlsMaterial(Path directory, Path serverKeyStore, Path deviceKeyStore, Path serverTrustStore,
            Path deviceTrustStore, int port) {

        X509Certificate deviceCertificate() throws Exception {
            return (X509Certificate) keyStore(deviceKeyStore).getCertificate("device");
        }

        PrivateKey devicePrivateKey() throws Exception {
            return (PrivateKey) keyStore(deviceKeyStore).getKey("device", STORE_PASSWORD);
        }

        SSLContext deviceClientContext() throws Exception {
            return sslContext(deviceKeyStore, deviceTrustStore, true);
        }

        SSLContext serverTrustOnlyContext() throws Exception {
            return sslContext(null, deviceTrustStore, false);
        }

        KeyStore keyStore(Path path) throws Exception {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(path)) {
                keyStore.load(input, STORE_PASSWORD);
            }
            return keyStore;
        }

        String negotiatedProtocol(HttpClient client, URI uri) throws Exception {
            return client.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString())
                    .sslSession().orElseThrow().getProtocol();
        }
    }
}
