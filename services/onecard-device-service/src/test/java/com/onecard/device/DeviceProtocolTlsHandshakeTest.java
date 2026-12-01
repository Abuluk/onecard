package com.onecard.device;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onecard.device.dto.SetDeviceShadowDTO;
import com.onecard.device.service.DeviceShadowService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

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
    private final DeviceShadowService shadowService;

    @Autowired
    DeviceProtocolTlsHandshakeTest(JdbcTemplate jdbc, DeviceShadowService shadowService) {
        this.jdbc = jdbc;
        this.shadowService = shadowService;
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
        deleteTlsDirectory(TLS.directory());
        assertThat(Files.exists(TLS.directory())).isFalse();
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

    @Test
    @EnabledIfEnvironmentVariable(named = "DEVICE_SIMULATOR_E2E_ENABLED", matches = "true")
    void simulatesThreeTerminalsAcrossEventTypesCommandsAndAuthenticationFailures() throws Exception {
        String tenantId = "phase5-simulator-" + UUID.randomUUID().toString().substring(0, 8);
        List<String> terminalIds = List.of("terminal-sim-01", "terminal-sim-02", "terminal-sim-03");
        List<SimulatorDevice> devices = TLS.simulatorDevices();
        Map<String, UUID> commandIds = new HashMap<>();
        try {
            for (int index = 0; index < terminalIds.size(); index++) {
                String terminalId = terminalIds.get(index);
                registerSimulatorDevice(tenantId, terminalId, devices.get(index).certificate());
                shadowService.setDesired(tenantId, terminalId, "phase5-shadow-" + terminalId,
                        new SetDeviceShadowDTO(0L, JsonMapper.builder().build().readTree("{\"simulator\":true}")),
                        "phase5-simulator-test");
                commandIds.put(terminalId, seedCommand(tenantId, terminalId));
            }

            long nextSequence = 2;
            for (String eventType : List.of("CONSUMPTION", "ACCESS", "VERIFICATION")) {
                Map<String, Map<String, JsonNode>> results = runSimulator(tenantId, terminalIds, eventType,
                        nextSequence, false, 0);
                assertSimulatorRun(results, terminalIds, nextSequence == 2);
                assertOutboxEvents(tenantId, terminalIds, results, eventType);
                if (nextSequence == 2) assertCommandAcknowledgements(tenantId, terminalIds, results, commandIds);
                nextSequence = nextExpectedSequence(tenantId, terminalIds.getFirst());
                for (String terminalId : terminalIds) {
                    assertThat(nextExpectedSequence(tenantId, terminalId)).isEqualTo(nextSequence);
                }
            }

            List<Map<String, Object>> successfulOutboxEvents = jdbc.queryForList(
                    "SELECT terminal_id, event_type, local_seq_no, message_id FROM device_outbox "
                            + "WHERE tenant_id = ? ORDER BY terminal_id, local_seq_no", tenantId);
            assertThat(successfulOutboxEvents).hasSize(terminalIds.size() * 3);
            int outboxCountBeforeAuthenticationFailures = successfulOutboxEvents.size();
            Map<String, Map<String, JsonNode>> invalidSignature = runSimulator(tenantId, terminalIds,
                    "VERIFICATION", nextSequence, true, 0);
            Map<String, Map<String, JsonNode>> invalidClock = runSimulator(tenantId, terminalIds,
                    "VERIFICATION", nextSequence, false, 121);
            for (String terminalId : terminalIds) {
                assertThat(response(invalidSignature, terminalId, "event").path("status").asInt()).isEqualTo(401);
                assertThat(response(invalidClock, terminalId, "event").path("status").asInt()).isEqualTo(401);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id = ?", Integer.class,
                    tenantId)).isEqualTo(outboxCountBeforeAuthenticationFailures);
        } finally {
            cleanupSimulatorTenant(tenantId);
        }
    }

    private void registerSimulatorDevice(String tenantId, String terminalId, X509Certificate certificate)
            throws Exception {
        String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(certificate.getEncoded()));
        String serialNumber = certificate.getSerialNumber().toString(16);
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant certificateNotAfter = certificate.getNotAfter().toInstant();
        jdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, ?, ?, 'REGISTERED', ?, ?)",
                tenantId, terminalId, fingerprint, serialNumber, java.sql.Timestamp.from(certificateNotAfter),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
        jdbc.update("INSERT INTO device_certificate (certificate_fingerprint, tenant_id, terminal_id, "
                        + "certificate_serial_number, certificate_not_after, lifecycle_status, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, 'CURRENT', ?, ?)", fingerprint, tenantId, terminalId, serialNumber,
                java.sql.Timestamp.from(certificateNotAfter), java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
    }

    private UUID seedCommand(String tenantId, String terminalId) {
        UUID commandId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(600);
        jdbc.update("INSERT INTO device_command_sequence (tenant_id, terminal_id, next_command_version, "
                        + "create_time, update_time) VALUES (?, ?, 2, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))",
                tenantId, terminalId);
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, command_type, "
                        + "command_version, expires_at, payload_digest, payload_json, status, created_by, request_digest, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, 'SYNC_CLOCK', 1, ?, ?, '{\"epoch\":1}', "
                        + "'PENDING', 'simulator-test', ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))",
                tenantId, terminalId, commandId.toString(), "simulator-" + UUID.randomUUID(),
                java.sql.Timestamp.from(expiresAt), "a".repeat(64), "b".repeat(64));
        return commandId;
    }

    private Map<String, Map<String, JsonNode>> runSimulator(String tenantId, List<String> terminalIds,
            String eventType, long firstBusinessSequence, boolean invalidSignature, int clockOffsetSeconds)
            throws Exception {
        Path repositoryRoot = Path.of(System.getProperty("user.dir")).getParent().getParent();
        Path simulator = repositoryRoot.resolve("terminals/onecard-terminal-common/tools/device-phase5-simulator.mjs");
        Path output = TLS.directory().resolve("simulator-" + eventType + "-" + clockOffsetSeconds + ".log");
        List<SimulatorDevice> devices = TLS.simulatorDevices();
        String nodeBinary = System.getenv().getOrDefault("NODE_BINARY", "node");
        ProcessBuilder processBuilder = new ProcessBuilder(nodeBinary, simulator.toString())
                .directory(repositoryRoot.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
        Map<String, String> environment = processBuilder.environment();
        List<String> privateKeyFiles = new ArrayList<>();
        for (SimulatorDevice device : devices) privateKeyFiles.add(device.privateKeyFile().toString());
        environment.put("BASE_URL", "https://localhost:" + TLS.port());
        environment.put("TENANT_ID", tenantId);
        environment.put("TERMINAL_IDS", String.join(",", terminalIds));
        environment.put("DEVICE_CERT_FILES", String.join(",", devices.stream()
                .map(device -> device.certificateFile().toString()).toList()));
        environment.put("DEVICE_KEY_FILES", String.join(",", privateKeyFiles));
        environment.put("DEVICE_CA_FILE", TLS.serverCertificate().toString());
        environment.put("SIMULATOR_FIRST_BUSINESS_SEQ_NO", Long.toString(firstBusinessSequence));
        environment.put("SIMULATOR_INVALID_SIGNATURE", Boolean.toString(invalidSignature));
        environment.put("SIMULATOR_CLOCK_OFFSET_SECONDS", Integer.toString(clockOffsetSeconds));
        environment.put("EVENT_TYPE", eventType);

        Process process = processBuilder.start();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Device simulator timed out after 60 seconds");
        }
        String processOutput = Files.readString(output, StandardCharsets.UTF_8);
        assertThat(process.exitValue()).as(processOutput).isZero();

        JsonMapper jsonMapper = JsonMapper.builder().build();
        Map<String, Map<String, JsonNode>> responses = new HashMap<>();
        Set<String> responseNames = Set.of("activation", "heartbeat", "event", "shadowReport", "duplicate",
                "delayedHeartbeat", "staleHeartbeat", "commands", "acknowledgement");
        for (String line : processOutput.lines().toList()) {
            JsonNode result = jsonMapper.readTree(line);
            String terminalId = result.path("terminalId").asText();
            for (String responseName : responseNames) {
                if (result.has(responseName)) {
                    responses.computeIfAbsent(terminalId, ignored -> new HashMap<>())
                            .put(responseName, result.get(responseName));
                    break;
                }
            }
        }
        return responses;
    }

    private void assertSimulatorRun(Map<String, Map<String, JsonNode>> results, List<String> terminalIds,
            boolean commandsSeeded) throws Exception {
        for (String terminalId : terminalIds) {
            assertStatus(results, terminalId, "activation", 200);
            assertStatus(results, terminalId, "heartbeat", 202);
            assertStatus(results, terminalId, "event", 202);
            assertStatus(results, terminalId, "shadowReport", 200, 202);
            assertStatus(results, terminalId, "duplicate", 200);
            assertStatus(results, terminalId, "delayedHeartbeat", 202);
            assertStatus(results, terminalId, "staleHeartbeat", 200);
            assertStatus(results, terminalId, "commands", 200);
            assertThat(responseBody(results, terminalId, "event").path("data").path("receiptStatus").asText())
                    .isEqualTo("ACCEPTED");
            assertThat(responseBody(results, terminalId, "duplicate").path("data").path("receiptStatus").asText())
                    .isEqualTo("DUPLICATE");
            assertThat(responseBody(results, terminalId, "staleHeartbeat").path("data")
                    .path("receiptStatus").asText()).isEqualTo("STALE");
            if (commandsSeeded) {
                assertThat(responseBody(results, terminalId, "commands").path("data").path("commands").size())
                        .isEqualTo(1);
                assertStatus(results, terminalId, "acknowledgement", 202);
            }
        }
    }

    private void assertOutboxEvents(String tenantId, List<String> terminalIds,
            Map<String, Map<String, JsonNode>> results, String expectedType) throws Exception {
        for (String terminalId : terminalIds) {
            String messageId = responseBody(results, terminalId, "event").path("data").path("messageId").asText();
            assertThat(jdbc.queryForObject("SELECT event_type FROM device_outbox WHERE tenant_id = ? "
                    + "AND terminal_id = ? AND message_id = ?", String.class, tenantId, terminalId, messageId))
                    .isEqualTo(expectedType);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id = ? "
                    + "AND terminal_id = ? AND message_id = ?", Integer.class, tenantId, terminalId, messageId))
                    .isEqualTo(1);
        }
    }

    private void assertCommandAcknowledgements(String tenantId, List<String> terminalIds,
            Map<String, Map<String, JsonNode>> results, Map<String, UUID> commandIds) throws Exception {
        for (String terminalId : terminalIds) {
            JsonNode commands = responseBody(results, terminalId, "commands").path("data").path("commands");
            assertThat(commands.get(0).path("commandId").asText()).isEqualTo(commandIds.get(terminalId).toString());
            assertThat(jdbc.queryForObject("SELECT status FROM device_command WHERE tenant_id = ? "
                    + "AND terminal_id = ? AND command_id = ?", String.class, tenantId, terminalId,
                    commandIds.get(terminalId).toString())).isEqualTo("ACKNOWLEDGED");
            assertThat(jdbc.queryForObject("SELECT delivery_status FROM device_command_delivery WHERE tenant_id = ? "
                    + "AND terminal_id = ? AND command_id = ? AND attempt_number = 1", String.class, tenantId,
                    terminalId, commandIds.get(terminalId).toString())).isEqualTo("ACKNOWLEDGED");
        }
    }

    private static void assertStatus(Map<String, Map<String, JsonNode>> results, String terminalId,
            String responseName, int... acceptedStatuses) {
        JsonNode response = response(results, terminalId, responseName);
        assertThat(response).as("%s for %s", responseName, terminalId).isNotNull();
        assertThat(acceptedStatuses).contains(response.path("status").asInt());
    }

    private static JsonNode response(Map<String, Map<String, JsonNode>> results, String terminalId,
            String responseName) {
        Map<String, JsonNode> terminalResults = results.get(terminalId);
        return terminalResults == null ? null : terminalResults.get(responseName);
    }

    private static JsonNode responseBody(Map<String, Map<String, JsonNode>> results, String terminalId,
            String responseName) throws Exception {
        JsonMapper jsonMapper = JsonMapper.builder().build();
        return jsonMapper.readTree(response(results, terminalId, responseName).path("body").asText());
    }

    private long nextExpectedSequence(String tenantId, String terminalId) {
        return jdbc.queryForObject("SELECT next_expected_local_seq_no FROM device_event_sequence "
                + "WHERE tenant_id = ? AND terminal_id = ?", Long.class, tenantId, terminalId);
    }

    private void cleanupSimulatorTenant(String tenantId) {
        for (String table : List.of("device_command_delivery", "device_command", "device_command_sequence",
                "device_outbox_replay_operation", "device_outbox", "device_shadow_report",
                "device_shadow_operation", "device_shadow", "device_heartbeat", "device_connection_state",
                "device_inbox", "device_activation_proof", "device_message_identity", "device_message_sequence",
                "device_event_sequence", "device_nonce", "device_certificate", "device_audit_event",
                "device_management_operation", "device_registry")) {
            jdbc.update("DELETE FROM " + table + " WHERE tenant_id = ?", tenantId);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ?", Integer.class,
                    tenantId)).as("tenant cleanup for %s", table).isZero();
        }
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
        Path directory = null;
        try {
            directory = Files.createTempDirectory("onecard-device-mtls-");
            Path serverKeyStore = directory.resolve("server.p12");
            Path deviceKeyStore = directory.resolve("device.p12");
            Path serverTrustStore = directory.resolve("server-trust.p12");
            Path deviceTrustStore = directory.resolve("device-trust.p12");
            Path serverCertificate = directory.resolve("server.crt");
            Path deviceCertificate = directory.resolve("device.crt");
            List<SimulatorDevice> simulatorDevices = new ArrayList<>();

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
            for (int index = 1; index <= 3; index++) {
                String alias = "simulator-device-" + index;
                Path simulatorKeyStore = directory.resolve(alias + ".p12");
                Path simulatorCertificate = directory.resolve(alias + ".crt");
                runKeytool("-genkeypair", "-alias", alias, "-keyalg", "EC", "-groupname", "secp256r1",
                        "-validity", "2", "-dname", "CN=" + alias, "-ext", "KU=digitalSignature",
                        "-ext", "EKU=clientAuth", "-storetype", "PKCS12", "-keystore",
                        simulatorKeyStore.toString(), "-storepass", new String(STORE_PASSWORD), "-keypass",
                        new String(STORE_PASSWORD));
                runKeytool("-exportcert", "-rfc", "-alias", alias, "-keystore", simulatorKeyStore.toString(),
                        "-storepass", new String(STORE_PASSWORD), "-file", simulatorCertificate.toString());
                importCertificate(serverTrustStore, alias, simulatorCertificate);
                simulatorDevices.add(new SimulatorDevice(simulatorKeyStore, simulatorCertificate, alias));
            }
            return new TlsMaterial(directory, serverKeyStore, deviceKeyStore, serverTrustStore, deviceTrustStore,
                    serverCertificate, List.copyOf(simulatorDevices), reservePort());
        } catch (Exception exception) {
            if (directory != null) {
                try {
                    deleteTlsDirectory(directory);
                } catch (IOException cleanupFailure) {
                    exception.addSuppressed(cleanupFailure);
                }
            }
            throw new IllegalStateException("Unable to create temporary device TLS test certificates", exception);
        }
    }

    private static void deleteTlsDirectory(Path directory) throws IOException {
        if (!Files.exists(directory)) return;
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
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

    private static KeyStore loadKeyStore(Path path) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(path)) {
            keyStore.load(input, STORE_PASSWORD);
        }
        return keyStore;
    }

    private record SimulatorDevice(Path keyStorePath, Path certificateFile, String alias) {

        X509Certificate certificate() throws Exception {
            return (X509Certificate) loadKeyStore(keyStorePath).getCertificate(alias);
        }

        Path privateKeyFile() throws Exception {
            PrivateKey privateKey = (PrivateKey) loadKeyStore(keyStorePath).getKey(alias, STORE_PASSWORD);
            String pem = "-----BEGIN PRIVATE KEY-----\n"
                    + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                            .encodeToString(privateKey.getEncoded())
                    + "\n-----END PRIVATE KEY-----\n";
            Path privateKeyFile = keyStorePath.getParent().resolve(alias + ".pem");
            Files.writeString(privateKeyFile, pem, StandardCharsets.US_ASCII);
            return privateKeyFile;
        }
    }

    private record TlsMaterial(Path directory, Path serverKeyStore, Path deviceKeyStore, Path serverTrustStore,
            Path deviceTrustStore, Path serverCertificate, List<SimulatorDevice> simulatorDevices, int port) {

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
