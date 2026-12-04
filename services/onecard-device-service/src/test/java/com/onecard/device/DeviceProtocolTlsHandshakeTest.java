package com.onecard.device;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.dto.SetDeviceShadowDTO;
import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.service.DeviceOutboxRelay;
import com.onecard.device.service.DeviceShadowService;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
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
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
    private final DeviceOutboxMapper deviceOutboxMapper;
    private final DeviceShadowService shadowService;
    private final HikariDataSource dataSource;
    private final MeterRegistry meterRegistry;

    @Autowired
    DeviceProtocolTlsHandshakeTest(JdbcTemplate jdbc, DeviceOutboxMapper deviceOutboxMapper,
            DeviceShadowService shadowService, HikariDataSource dataSource, MeterRegistry meterRegistry) {
        this.jdbc = jdbc;
        this.deviceOutboxMapper = deviceOutboxMapper;
        this.shadowService = shadowService;
        this.dataSource = dataSource;
        this.meterRegistry = meterRegistry;
    }

    @DynamicPropertySource
    static void tlsProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:device_protocol_tls;MODE=MySQL;DB_CLOSE_DELAY=-1");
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

    @Test
    @EnabledIfEnvironmentVariable(named = "DEVICE_LOAD_BASELINE_ENABLED", matches = "true")
    void recordsFourSiteOneHundredFiftyDeviceConsumptionLoadBaseline() throws Exception {
        List<SimulatorDevice> devices = TLS.simulatorDevices();
        assertThat(devices).hasSize(150);
        String runId = UUID.randomUUID().toString().substring(0, 8);
        List<String> siteIds = List.of("phase5-load-site-1-" + runId, "phase5-load-site-2-" + runId,
                "phase5-load-site-3-" + runId, "phase5-load-site-4-" + runId);
        List<String> tenantIds = new ArrayList<>(150);
        List<String> terminalIds = new ArrayList<>(150);
        try {
            for (int index = 0; index < devices.size(); index++) {
                String tenantId = siteIds.get(index % siteIds.size());
                String terminalId = "terminal-" + String.format("%03d", index + 1);
                tenantIds.add(tenantId);
                terminalIds.add(terminalId);
                registerSimulatorDevice(tenantId, terminalId, devices.get(index).certificate());
            }
            var operatingSystem = (com.sun.management.OperatingSystemMXBean)
                    ManagementFactory.getOperatingSystemMXBean();
            ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
            long cpuBefore = operatingSystem.getProcessCpuTime();
            long heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            long[] gcBefore = garbageCollectionTotals();
            AtomicInteger peakActiveConnections = new AtomicInteger();
            AtomicInteger peakThreadCount = new AtomicInteger(threadBean.getThreadCount());
            ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor();
            sampler.scheduleAtFixedRate(() -> {
                peakActiveConnections.accumulateAndGet(dataSource.getHikariPoolMXBean().getActiveConnections(),
                        Math::max);
                peakThreadCount.accumulateAndGet(threadBean.getThreadCount(), Math::max);
            }, 0, 25, TimeUnit.MILLISECONDS);
            SimulatorRun run;
            try {
                run = runSimulator(tenantIds, terminalIds, "CONSUMPTION", 2, false, 0, 22, true);
            } finally {
                sampler.shutdownNow();
                sampler.awaitTermination(5, TimeUnit.SECONDS);
            }
            JsonNode summary = run.summary();
            assertThat(summary.path("terminalCount").asInt()).isEqualTo(150);
            assertThat(summary.path("eventCount").asInt()).isEqualTo(3300);
            assertThat(summary.path("acceptedEvents").asInt()).isEqualTo(3300);
            assertThat(summary.path("elapsedMs").asDouble()).isLessThanOrEqualTo(60_000);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id IN (?, ?, ?, ?) "
                    + "AND event_type = 'CONSUMPTION'", Integer.class, siteIds.toArray())).isEqualTo(3300);
            seedBackgroundOutbox(tenantIds, terminalIds, 1000);
            java.sql.Timestamp oldestPending = jdbc.queryForObject("SELECT MIN(create_time) FROM device_outbox "
                    + "WHERE delivery_status = 'PENDING' AND tenant_id IN (?, ?, ?, ?)",
                    java.sql.Timestamp.class, siteIds.toArray());
            long[] gcAfter = garbageCollectionTotals();
            Map<String, Object> report = new java.util.LinkedHashMap<>();
            report.put("sites", 4);
            report.put("terminals", 150);
            report.put("workload", summary);
            report.put("processCpuTimeDeltaNanos", operatingSystem.getProcessCpuTime() - cpuBefore);
            report.put("availableProcessors", operatingSystem.getAvailableProcessors());
            report.put("heapUsedBeforeBytes", heapBefore);
            report.put("heapUsedAfterBytes", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
            report.put("gcCollectionCountDelta", gcAfter[0] - gcBefore[0]);
            report.put("gcCollectionTimeDeltaMs", gcAfter[1] - gcBefore[1]);
            report.put("peakJvmThreadCount", peakThreadCount.get());
            report.put("hikariMaximumPoolSize", dataSource.getMaximumPoolSize());
            report.put("peakHikariActiveConnections", peakActiveConnections.get());
            report.put("consumptionOutboxEvents", 3300);
            report.put("stateOutboxEvents", 150);
            report.put("backgroundOutboxEvents", 2000);
            report.put("pendingOutboxEvents", 5450);
            report.put("oldestPendingAgeMs", Duration.between(oldestPending.toInstant(), Instant.now()).toMillis());
            long recoveryStartedAt = System.nanoTime();
            int pendingConsumption = pendingOutboxCount("CONSUMPTION");
            DefaultMQProducer producer = mock(DefaultMQProducer.class);
            SendResult sendResult = mock(SendResult.class);
            when(sendResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
            when(producer.send(any(Message.class))).thenReturn(sendResult);
            DeviceOutboxRelay relay = new DeviceOutboxRelay(deviceOutboxMapper, producer,
                    "onecard-device-consumption", "onecard-device-access", "onecard-device-verification",
                    100, 25, 20, 100, 250, meterRegistry);
            int batches = 0;
            while (pendingConsumption > 0 && batches < 1000) {
                relay.publishPending();
                batches++;
                pendingConsumption = pendingOutboxCount("CONSUMPTION");
            }
            assertThat(pendingConsumption).isZero();
            int pendingBackground = jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox "
                    + "WHERE delivery_status = 'PENDING' AND event_type IN ('ACCESS', 'VERIFICATION')",
                    Integer.class);
            assertThat(pendingBackground).isEqualTo(2000);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id IN (?, ?, ?, ?) "
                    + "AND delivery_status = 'PUBLISHED' AND event_type = 'CONSUMPTION'", Integer.class,
                    siteIds.toArray())).isEqualTo(3300);
            report.put("mockConsumptionRecoveryDrainMs", (System.nanoTime() - recoveryStartedAt) / 1_000_000);

            recoveryStartedAt = System.nanoTime();
            int pendingState = pendingOutboxCount("DEVICE_STATE");
            assertThat(pendingState).isEqualTo(150);
            batches = 0;
            while (pendingState > 0 && batches < 1000) {
                relay.publishPendingDeviceState();
                batches++;
                pendingState = pendingOutboxCount("DEVICE_STATE");
            }
            assertThat(pendingState).isZero();
            report.put("mockStateRecoveryDrainMs", (System.nanoTime() - recoveryStartedAt) / 1_000_000);

            recoveryStartedAt = System.nanoTime();
            batches = 0;
            while (pendingBackground > 0 && batches < 1000) {
                relay.publishBackgroundPending();
                batches++;
                pendingBackground = jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox "
                        + "WHERE delivery_status = 'PENDING' AND event_type IN ('ACCESS', 'VERIFICATION')",
                        Integer.class);
            }
            assertThat(pendingBackground).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id IN (?, ?, ?, ?) "
                    + "AND delivery_status = 'PUBLISHED' AND event_type IN ('ACCESS', 'VERIFICATION')",
                    Integer.class, siteIds.toArray())).isEqualTo(2000);
            report.put("mockBackgroundRecoveryDrainMs", (System.nanoTime() - recoveryStartedAt) / 1_000_000);
            report.put("remainingPendingOutboxEvents", pendingConsumption + pendingBackground + pendingState);
            System.out.println("DEVICE_PHASE5_LOAD_REPORT=" + JsonMapper.builder().build().writeValueAsString(report));
        } finally {
            siteIds.forEach(this::cleanupSimulatorTenant);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DEVICE_LOAD_BASELINE_ENABLED", matches = "true")
    void recordsOneHundredFiftyDeviceReconnectStormBaseline() throws Exception {
        List<SimulatorDevice> devices = TLS.simulatorDevices();
        assertThat(devices).hasSize(150);
        String runId = UUID.randomUUID().toString().substring(0, 8);
        List<String> siteIds = List.of("phase5-reconnect-site-1-" + runId,
                "phase5-reconnect-site-2-" + runId, "phase5-reconnect-site-3-" + runId,
                "phase5-reconnect-site-4-" + runId);
        List<String> tenantIds = new ArrayList<>(150);
        List<String> terminalIds = new ArrayList<>(150);
        try {
            for (int index = 0; index < devices.size(); index++) {
                String tenantId = siteIds.get(index % siteIds.size());
                String terminalId = "terminal-" + String.format("%03d", index + 1);
                tenantIds.add(tenantId);
                terminalIds.add(terminalId);
                registerSimulatorDevice(tenantId, terminalId, devices.get(index).certificate());
            }
            runSimulator(tenantIds, terminalIds, "CONSUMPTION", 2, false, 0, 1, true);
            Instant offlineSince = Instant.now().minusSeconds(120);
            int expiredConnections = jdbc.update("UPDATE device_connection_state SET last_heartbeat_at = ? "
                            + "WHERE tenant_id IN (?, ?, ?, ?)", java.sql.Timestamp.from(offlineSince),
                    siteIds.get(0), siteIds.get(1), siteIds.get(2), siteIds.get(3));
            assertThat(expiredConnections).isEqualTo(150);

            var operatingSystem = (com.sun.management.OperatingSystemMXBean)
                    ManagementFactory.getOperatingSystemMXBean();
            long cpuBefore = operatingSystem.getProcessCpuTime();
            long heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            long[] gcBefore = garbageCollectionTotals();
            ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
            int threadsBefore = threadBean.getThreadCount();
            AtomicInteger peakActiveConnections = new AtomicInteger(dataSource.getHikariPoolMXBean()
                    .getActiveConnections());
            AtomicInteger peakThreadCount = new AtomicInteger(threadsBefore);
            ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor();
            sampler.scheduleAtFixedRate(() -> {
                peakActiveConnections.accumulateAndGet(dataSource.getHikariPoolMXBean().getActiveConnections(),
                        Math::max);
                peakThreadCount.accumulateAndGet(threadBean.getThreadCount(), Math::max);
            }, 0, 25, TimeUnit.MILLISECONDS);
            Instant reconnectStartedAt = Instant.now();
            long reconnectStartedAtNanos = System.nanoTime();
            SimulatorRun run;
            try {
                run = runSimulator(tenantIds, terminalIds, "HEARTBEAT_ONLY", 100, false, 0, 1, true);
            } finally {
                sampler.shutdownNow();
                sampler.awaitTermination(5, TimeUnit.SECONDS);
            }
            long reconnectElapsedMs = (System.nanoTime() - reconnectStartedAtNanos) / 1_000_000;

            for (String terminalId : terminalIds) {
                assertStatus(run.responses(), terminalId, "heartbeat", 202);
            }
            assertThat(run.summary().path("eventCount").asInt()).isZero();
            assertThat(run.summary().path("heartbeatCount").asInt()).isEqualTo(150);
            assertThat(run.summary().path("acceptedHeartbeats").asInt()).isEqualTo(150);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_connection_state "
                    + "WHERE tenant_id IN (?, ?, ?, ?) AND last_heartbeat_at > ?", Integer.class,
                    siteIds.get(0), siteIds.get(1), siteIds.get(2), siteIds.get(3),
                    java.sql.Timestamp.from(offlineSince))).isEqualTo(150);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event WHERE tenant_id IN (?, ?, ?, ?) "
                    + "AND action = 'DEVICE_RECONNECTED' AND create_time >= ?", Integer.class,
                    siteIds.get(0), siteIds.get(1), siteIds.get(2), siteIds.get(3),
                    java.sql.Timestamp.from(offlineSince))).isEqualTo(150);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id IN (?, ?, ?, ?) "
                    + "AND event_type = 'DEVICE_STATE' AND payload_json LIKE '%CONNECTION_ONLINE%' "
                    + "AND create_time >= ?", Integer.class, siteIds.get(0), siteIds.get(1), siteIds.get(2),
                    siteIds.get(3), java.sql.Timestamp.from(reconnectStartedAt))).isEqualTo(150);

            long[] gcAfter = garbageCollectionTotals();
            Map<String, Object> report = new java.util.LinkedHashMap<>();
            report.put("sites", siteIds.size());
            report.put("terminals", terminalIds.size());
            report.put("timedOutConnections", expiredConnections);
            report.put("reconnectedConnections", 150);
            report.put("elapsedMs", reconnectElapsedMs);
            report.put("heartbeatsPerSecond", 150_000.0 / reconnectElapsedMs);
            report.put("heartbeatLatencyMs", JsonMapper.builder().build()
                    .readTree(run.summary().path("heartbeatLatencyMs").toString()));
            report.put("processCpuTimeDeltaNanos", operatingSystem.getProcessCpuTime() - cpuBefore);
            report.put("heapUsedBeforeBytes", heapBefore);
            report.put("heapUsedAfterBytes", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
            report.put("gcCollectionCountDelta", gcAfter[0] - gcBefore[0]);
            report.put("gcCollectionTimeDeltaMs", gcAfter[1] - gcBefore[1]);
            report.put("jvmThreadCountBefore", threadsBefore);
            report.put("peakJvmThreadCount", peakThreadCount.get());
            report.put("peakHikariActiveConnections", peakActiveConnections.get());
            report.put("stateNotifications", 150);
            System.out.println("DEVICE_PHASE5_RECONNECT_STORM_REPORT="
                    + JsonMapper.builder().build().writeValueAsString(report));
        } finally {
            siteIds.forEach(this::cleanupSimulatorTenant);
        }
    }

    private void seedBackgroundOutbox(List<String> tenantIds, List<String> terminalIds, int eventsPerType) {
        Instant createdAt = Instant.now().minusSeconds(600);
        for (int eventIndex = 0; eventIndex < eventsPerType; eventIndex++) {
            int deviceIndex = eventIndex % terminalIds.size();
            for (DeviceEventType eventType : List.of(DeviceEventType.ACCESS, DeviceEventType.VERIFICATION)) {
                DeviceOutboxEvent event = new DeviceOutboxEvent(UUID.randomUUID(), tenantIds.get(deviceIndex),
                        terminalIds.get(deviceIndex), UUID.randomUUID(), 10_000L + eventIndex, eventType, 1,
                        "{\"baseline\":true}", createdAt);
                deviceOutboxMapper.insert(event, createdAt);
            }
        }
    }

    private int pendingOutboxCount(String eventType) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE delivery_status = 'PENDING' "
                + "AND event_type = ?", Integer.class, eventType);
    }

    private static long[] garbageCollectionTotals() {
        long count = 0;
        long time = 0;
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (collector.getCollectionCount() >= 0) count += collector.getCollectionCount();
            if (collector.getCollectionTime() >= 0) time += collector.getCollectionTime();
        }
        return new long[]{count, time};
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
        return runSimulator(java.util.Collections.nCopies(terminalIds.size(), tenantId), terminalIds, eventType,
                firstBusinessSequence, invalidSignature, clockOffsetSeconds, 1, false).responses();
    }

    private SimulatorRun runSimulator(List<String> tenantIds, List<String> terminalIds, String eventType,
            long firstBusinessSequence, boolean invalidSignature, int clockOffsetSeconds, int eventCount,
            boolean eventOnly) throws Exception {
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
        environment.put("TENANT_ID", tenantIds.getFirst());
        environment.put("TERMINAL_TENANT_IDS", String.join(",", tenantIds));
        environment.put("TERMINAL_IDS", String.join(",", terminalIds));
        environment.put("DEVICE_CERT_FILES", String.join(",", devices.stream()
                .map(device -> device.certificateFile().toString()).toList()));
        environment.put("DEVICE_KEY_FILES", String.join(",", privateKeyFiles));
        environment.put("DEVICE_CA_FILE", TLS.serverCertificate().toString());
        environment.put("SIMULATOR_FIRST_BUSINESS_SEQ_NO", Long.toString(firstBusinessSequence));
        environment.put("SIMULATOR_INVALID_SIGNATURE", Boolean.toString(invalidSignature));
        environment.put("SIMULATOR_CLOCK_OFFSET_SECONDS", Integer.toString(clockOffsetSeconds));
        environment.put("SIMULATOR_EVENT_COUNT", Integer.toString(eventCount));
        environment.put("SIMULATOR_EVENT_ONLY", Boolean.toString(eventOnly));
        environment.put("SIMULATOR_HEARTBEAT_ONLY", Boolean.toString("HEARTBEAT_ONLY".equals(eventType)));
        environment.put("SIMULATOR_HEARTBEAT_ONLY", Boolean.toString("HEARTBEAT_ONLY".equals(eventType)));
        if (eventOnly) {
            environment.put("SIMULATOR_DUPLICATES", "false");
            environment.put("SIMULATOR_STALE", "false");
        }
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
        JsonNode summary = null;
        Set<String> responseNames = Set.of("activation", "heartbeat", "event", "shadowReport", "duplicate",
                "delayedHeartbeat", "staleHeartbeat", "commands", "acknowledgement");
        for (String line : processOutput.lines().toList()) {
            JsonNode result = jsonMapper.readTree(line);
            if ("load-summary".equals(result.path("type").asText())) {
                summary = result;
                continue;
            }
            String terminalId = result.path("terminalId").asText();
            for (String responseName : responseNames) {
                if (result.has(responseName)) {
                    responses.computeIfAbsent(terminalId, ignored -> new HashMap<>())
                            .put(responseName, result.get(responseName));
                    break;
                }
            }
        }
        return new SimulatorRun(responses, summary);
    }

    private record SimulatorRun(Map<String, Map<String, JsonNode>> responses, JsonNode summary) {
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
            int simulatorDeviceCount = Integer.parseInt(System.getenv()
                    .getOrDefault("DEVICE_SIMULATOR_CERTIFICATE_COUNT", "3"));
            if (simulatorDeviceCount < 3 || simulatorDeviceCount > 1000) {
                throw new IllegalArgumentException("DEVICE_SIMULATOR_CERTIFICATE_COUNT must be between 3 and 1000");
            }
            for (int index = 1; index <= simulatorDeviceCount; index++) {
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
