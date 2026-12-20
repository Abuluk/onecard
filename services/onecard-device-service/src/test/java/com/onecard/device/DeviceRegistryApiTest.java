package com.onecard.device;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onecard.device.dto.RegisterDeviceDTO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceRegistryApiTest {

    private static final String ISSUER = "http://issuer.test/realms/onecard-dev";
    private static final String AUDIENCE = "onecard-device-service";
    private static final String KEY_ID = "device-service-test-key";
    private static final KeyPair SIGNING_KEY = generateKeyPair();
    private static final KeyPair WRONG_SIGNING_KEY = generateKeyPair();
    private static final JwksServer JWKS_SERVER = new JwksServer();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private com.onecard.device.service.DeviceRegistryService registryService;

    @DynamicPropertySource
    static void securityAndDatabaseProperties(DynamicPropertyRegistry registry) {
        registry.add("onecard.security.issuer-uri", () -> ISSUER);
        registry.add("onecard.security.audience", () -> AUDIENCE);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", JWKS_SERVER::uri);
        registry.add("onecard.security.callers.registry-manage", () -> "device-provisioner");
        registry.add("onecard.security.callers.capability-manage", () -> "device-capability-assessor");
        registry.add("onecard.security.callers.registry-read", () -> "onecard-transaction-to-device");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", JWKS_SERVER::uri);
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:device_registry_http;MODE=MySQL;DB_CLOSE_DELAY=-1");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("onecard.device.registry.enabled", () -> true);
        registry.add("onecard.device.registry.browser-admin.tenant-id", () -> "default");
        registry.add("onecard.device.internal.registry-read.enabled", () -> true);
        registry.add("onecard.device.access-capability.management-enabled", () -> true);
    }

    @AfterAll
    static void closeJwksServer() {
        JWKS_SERVER.close();
    }

    @BeforeEach
    void clearRegistry() {
        jdbc.update("DELETE FROM device_access_capability");
        jdbc.update("DELETE FROM device_outbox_replay_operation");
        jdbc.update("DELETE FROM device_outbox");
        jdbc.update("DELETE FROM device_shadow_operation");
        jdbc.update("DELETE FROM device_shadow");
        jdbc.update("DELETE FROM device_command_delivery");
        jdbc.update("DELETE FROM device_command");
        jdbc.update("DELETE FROM device_command_sequence");
        jdbc.update("DELETE FROM device_management_operation");
        jdbc.update("DELETE FROM device_audit_event");
        jdbc.update("DELETE FROM device_activation_proof");
        jdbc.update("DELETE FROM device_certificate");
        jdbc.update("DELETE FROM device_registry");
    }

    @Test
    void registrationRequiresAProvisioningTokenBoundToTheRequestedTenant() throws Exception {
        String body = registration("terminal-unauthorized", fingerprint('a'));
        String path = "/api/device/management/v1/tenants/school-a/devices";

        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mockMvc.perform(post(path).header("Authorization", bearer(token("school-a", "other-client",
                        "onecard.device.registry.manage")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path).header("Authorization", bearer(token("school-b", "device-provisioner",
                        "onecard.device.registry.manage")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path).header("Authorization", bearer(token("school-a", "device-provisioner",
                        "onecard.device.registry.read")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void browserAdministratorsCanManageOnlyTheConfiguredTenant() throws Exception {
        String defaultTenantPath = "/api/device/management/v1/tenants/default/devices/missing-device";
        mockMvc.perform(get(defaultTenantPath).header("Authorization", bearer(browserAdminToken("default"))))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(defaultTenantPath).header("Authorization",
                        bearer(token("default", "local-test-user", ""))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/missing-device")
                        .header("Authorization", bearer(browserAdminToken("school-a"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsInvalidIssuerAudienceSignatureAndExpiredTokens() throws Exception {
        String path = "/api/device/management/v1/tenants/school-a/devices";
        String body = registration("terminal-invalid-token", fingerprint('f'));
        String validToken = token("school-a", "device-provisioner", "onecard.device.registry.manage");
        String wrongIssuer = token("school-a", "device-provisioner", "onecard.device.registry.manage",
                "http://wrong-issuer.test", AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(60));
        String wrongAudience = token("school-a", "device-provisioner", "onecard.device.registry.manage",
                ISSUER, "different-service", SIGNING_KEY, Instant.now().plusSeconds(60));
        String wrongSignature = token("school-a", "device-provisioner", "onecard.device.registry.manage",
                ISSUER, AUDIENCE, WRONG_SIGNING_KEY, Instant.now().plusSeconds(60));
        String expired = token("school-a", "device-provisioner", "onecard.device.registry.manage",
                ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().minusSeconds(60));

        for (String invalidToken : List.of(wrongIssuer, wrongAudience, wrongSignature, expired)) {
            mockMvc.perform(post(path).header("Authorization", bearer(invalidToken))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post(path).header("Authorization", bearer(validToken))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void createsAnInactiveDeviceAndReplaysAnIdenticalRegistration() throws Exception {
        String path = "/api/device/management/v1/tenants/school-a/devices";
        String body = registration("canteen-01-counter-03", fingerprint('b'));
        String authorization = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));

        mockMvc.perform(post(path).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("REGISTERED"))
                .andExpect(jsonPath("$.data.tenantId").value("school-a"))
                .andExpect(jsonPath("$.data.certificateFingerprint").value(fingerprint('b')))
                .andExpect(jsonPath("$.data.certificateSerialNumber").doesNotExist());

        mockMvc.perform(post(path).header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REGISTERED"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_registry", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event", Integer.class)).isEqualTo(2);
    }

    @Test
    void registrationIsConcurrentAndCanonicalAcrossFingerprintCaseAndDatabasePrecision() throws Exception {
        RegisterDeviceDTO request = new RegisterDeviceDTO("terminal-race",
                com.onecard.device.api.dto.DeviceType.CONSUMPTION,
                com.onecard.device.api.dto.DeviceProtocol.HTTP_JSON,
                fingerprint('a').toUpperCase(), "01A4F0", Instant.parse("2030-11-27T00:00:00.123456789Z"));
        int attempts = 8;
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(attempts)) {
            var futures = java.util.stream.IntStream.range(0, attempts)
                    .mapToObj(index -> executor.submit(() -> {
                        ready.countDown();
                        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Start gate timed out");
                        return registryService.register("school-race", request, "device-provisioner");
                    }))
                    .toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<com.onecard.device.service.DeviceRegistrationOutcome> outcomes = new java.util.ArrayList<>();
            for (var future : futures) outcomes.add(future.get(10, TimeUnit.SECONDS));
            assertThat(outcomes.stream().filter(com.onecard.device.service.DeviceRegistrationOutcome::created)).hasSize(1);
            assertThat(outcomes).allSatisfy(outcome ->
                    assertThat(outcome.device().certificateFingerprint()).isEqualTo(fingerprint('a')));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_registry", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event", Integer.class)).isEqualTo(attempts);
    }

    @Test
    void rejectsChangedMetadataAndCertificateFingerprintReuse() throws Exception {
        String path = "/api/device/management/v1/tenants/school-a/devices";
        String authorization = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register(path, authorization, registration("terminal-a", fingerprint('c'))).andExpect(status().isCreated());

        register(path, authorization, registration("terminal-a", fingerprint('d')))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        register(path, authorization, registration("terminal-b", fingerprint('c')))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_CREDENTIAL_CONFLICT"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_registry", Integer.class)).isEqualTo(1);
    }

    @Test
    void suspendsAndRevokesDevicesWithIdempotentManagementOperations() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-lifecycle", fingerprint('1'))).andExpect(status().isCreated());
        String devicePath = "/api/device/management/v1/tenants/school-a/devices/terminal-lifecycle";
        String suspension = "{\"reasonCode\":\"SECURITY_CONCERN\"}";

        MockHttpServletRequestBuilder suspend = post(devicePath + "/suspend")
                .header("Authorization", managementToken)
                .header("Idempotency-Key", "suspend-terminal-lifecycle-1")
                .contentType(MediaType.APPLICATION_JSON).content(suspension);
        mockMvc.perform(suspend).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));
        mockMvc.perform(suspend).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));
        assertThat(jdbc.queryForObject("SELECT lifecycle_status FROM device_certificate "
                + "WHERE certificate_fingerprint = ?", String.class, fingerprint('1'))).isEqualTo("CURRENT");

        mockMvc.perform(post(devicePath + "/certificate-rotation").header("Authorization", managementToken)
                        .header("Idempotency-Key", "rotate-terminal-lifecycle-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"certificateFingerprint\":\"" + fingerprint('8')
                                + "\",\"certificateSerialNumber\":\"02B5A1\","
                                + "\"certificateNotAfter\":\"2031-11-27T00:00:00Z\","
                                + "\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        mockMvc.perform(post(devicePath + "/revoke").header("Authorization", managementToken)
                        .header("Idempotency-Key", "revoke-terminal-lifecycle-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonCode\":\"DEVICE_REPORTED_LOST\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVOKED"));

        mockMvc.perform(post(devicePath + "/suspend").header("Authorization", managementToken)
                        .header("Idempotency-Key", "suspend-terminal-lifecycle-1")
                        .contentType(MediaType.APPLICATION_JSON).content(suspension))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.data.certificateFingerprint").value(fingerprint('1')));

        mockMvc.perform(post(devicePath + "/suspend").header("Authorization", managementToken)
                        .header("Idempotency-Key", "suspend-terminal-lifecycle-2")
                        .contentType(MediaType.APPLICATION_JSON).content(suspension))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_STATE_CONFLICT"));
        mockMvc.perform(post(devicePath + "/certificate-rotation").header("Authorization", managementToken)
                        .header("Idempotency-Key", "rotate-terminal-lifecycle-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"certificateFingerprint\":\"" + fingerprint('5')
                                + "\",\"certificateSerialNumber\":\"03C6B2\","
                                + "\"certificateNotAfter\":\"2031-11-27T00:00:00Z\","
                                + "\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_STATE_CONFLICT"));

        assertThat(jdbc.queryForObject("SELECT status FROM device_registry WHERE tenant_id = ? AND terminal_id = ?",
                String.class, "school-a", "terminal-lifecycle")).isEqualTo("REVOKED");
        assertThat(jdbc.queryForObject("SELECT lifecycle_status FROM device_certificate WHERE certificate_fingerprint = ?",
                String.class, fingerprint('1'))).isEqualTo("REVOKED");
        assertThat(jdbc.queryForObject("SELECT lifecycle_status FROM device_certificate WHERE certificate_fingerprint = ?",
                String.class, fingerprint('8'))).isEqualTo("REVOKED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event", Integer.class)).isEqualTo(4);
    }

    @Test
    void resumeReturnsSuspendedDeviceToProofRequiredRegistrationState() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-resume", fingerprint('4'))).andExpect(status().isCreated());
        String devicePath = "/api/device/management/v1/tenants/school-a/devices/terminal-resume";
        mockMvc.perform(post(devicePath + "/suspend").header("Authorization", managementToken)
                        .header("Idempotency-Key", "suspend-terminal-resume")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"));

        MockHttpServletRequestBuilder resume = post(devicePath + "/resume")
                .header("Authorization", managementToken)
                .header("Idempotency-Key", "resume-terminal-resume")
                .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"MAINTENANCE\"}");
        mockMvc.perform(resume).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REGISTERED"));
        mockMvc.perform(resume).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REGISTERED"));

        mockMvc.perform(post(devicePath + "/resume").header("Authorization",
                        bearer(token("school-b", "device-provisioner", "onecard.device.registry.manage")))
                        .header("Idempotency-Key", "resume-terminal-resume-other-tenant")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND action = 'DEVICE_RESUME'",
                Integer.class, "school-a", "terminal-resume")).isEqualTo(1);
    }

    @Test
    void resumeIsRestrictedToSuspendedDevicesAndManagementCallers() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-resume-conflict", fingerprint('5'))).andExpect(status().isCreated());
        String devicePath = "/api/device/management/v1/tenants/school-a/devices/terminal-resume-conflict";

        mockMvc.perform(post(devicePath + "/resume").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "resume-terminal-conflict")
                        .content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(devicePath + "/resume").header("Authorization", managementToken)
                        .header("Idempotency-Key", "resume-terminal-conflict")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_STATE_CONFLICT"));
    }

    @Test
    void managementIdempotencyKeyCannotBeReusedWithDifferentInput() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-idempotency", fingerprint('2'))).andExpect(status().isCreated());
        String devicePath = "/api/device/management/v1/tenants/school-a/devices/terminal-idempotency";

        mockMvc.perform(post(devicePath + "/suspend").header("Authorization", managementToken)
                        .header("Idempotency-Key", "management-key-reused")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post(devicePath + "/revoke").header("Authorization", managementToken)
                        .header("Idempotency-Key", "management-key-reused")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        mockMvc.perform(post(devicePath + "/suspend").header("Authorization", managementToken)
                        .header("Idempotency-Key", "management-key-reused")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reasonCode\":\"SECURITY_CONCERN\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void rotatesCertificateFingerprintAndReplaysTheOriginalResult() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-rotation", fingerprint('3'))).andExpect(status().isCreated());
        String devicePath = "/api/device/management/v1/tenants/school-a/devices/terminal-rotation";
        String rotation = "{\"certificateFingerprint\":\"" + fingerprint('4')
                + "\",\"certificateSerialNumber\":\"02B5A1\","
                + "\"certificateNotAfter\":\"2031-11-27T00:00:00Z\","
                + "\"reasonCode\":\"MAINTENANCE\"}";
        MockHttpServletRequestBuilder rotate = post(devicePath + "/certificate-rotation")
                .header("Authorization", managementToken)
                .header("Idempotency-Key", "rotate-terminal-rotation-1")
                .contentType(MediaType.APPLICATION_JSON).content(rotation);

        mockMvc.perform(rotate).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REGISTERED"))
                .andExpect(jsonPath("$.data.certificateFingerprint").value(fingerprint('4')));
        mockMvc.perform(rotate).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REGISTERED"))
                .andExpect(jsonPath("$.data.certificateFingerprint").value(fingerprint('4')));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_registry WHERE certificate_fingerprint = ?",
                Integer.class, fingerprint('3'))).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_registry WHERE certificate_fingerprint = ?",
                Integer.class, fingerprint('4'))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT lifecycle_status FROM device_certificate WHERE certificate_fingerprint = ?",
                String.class, fingerprint('3'))).isEqualTo("REPLACED");
        assertThat(jdbc.queryForObject("SELECT lifecycle_status FROM device_certificate WHERE certificate_fingerprint = ?",
                String.class, fingerprint('4'))).isEqualTo("CURRENT");
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-reuse-old-certificate", fingerprint('3')))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_CREDENTIAL_CONFLICT"));
        mockMvc.perform(post(devicePath + "/certificate-rotation").header("Authorization", managementToken)
                        .header("Idempotency-Key", "rotate-terminal-rotation-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"certificateFingerprint\":\"" + fingerprint('3')
                                + "\",\"certificateSerialNumber\":\"01A4F0\","
                                + "\"certificateNotAfter\":\"2030-11-27T00:00:00Z\","
                                + "\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_CREDENTIAL_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event", Integer.class)).isEqualTo(2);
    }

    @Test
    void concurrentManagementRetriesCommitOneOperationAndAuditRecord() throws Exception {
        RegisterDeviceDTO registration = new RegisterDeviceDTO("terminal-operation-race",
                com.onecard.device.api.dto.DeviceType.CONSUMPTION,
                com.onecard.device.api.dto.DeviceProtocol.HTTP_JSON,
                fingerprint('6'), "01A4F0", Instant.parse("2030-11-27T00:00:00Z"));
        registryService.register("school-race", registration, "device-provisioner");
        int attempts = 6;
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(attempts);
        try {
            var futures = java.util.stream.IntStream.range(0, attempts)
                    .mapToObj(index -> executor.submit(() -> {
                        ready.countDown();
                        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Start gate timed out");
                        return registryService.suspend("school-race", "terminal-operation-race",
                                "suspend-operation-race", new com.onecard.device.dto.DeviceLifecycleDTO(
                                        com.onecard.device.dto.DeviceManagementReasonCode.MAINTENANCE),
                                "device-provisioner");
                    }))
                    .toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (var future : futures) {
                assertThat(future.get(10, TimeUnit.SECONDS).status())
                        .isEqualTo(com.onecard.device.api.dto.DeviceStatus.SUSPENDED);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_management_operation", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_audit_event", Integer.class)).isEqualTo(2);
    }

    @Test
    void validatesCertificateMetadataBeforeWriting() throws Exception {
        String body = registration("terminal-invalid", "not-a-certificate-fingerprint");

        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices")
                        .header("Authorization", bearer(token("school-a", "device-provisioner",
                                "onecard.device.registry.manage")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_registry", Integer.class)).isZero();
    }

    @Test
    void internalLookupRequiresTheReadScopeAllowedCallerAndMatchingTenant() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-read", fingerprint('e'))).andExpect(status().isCreated());
        String path = "/api/device/internal/v1/tenants/school-a/devices/terminal-read";

        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a", "wrong-client",
                        "onecard.device.registry.read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a", "onecard-transaction-to-device",
                        "onecard.device.registry.manage"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-b", "onecard-transaction-to-device",
                        "onecard.device.registry.read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a", "onecard-transaction-to-device",
                        "onecard.device.registry.read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.terminalId").value("terminal-read"));
    }

    @Test
    void internalCapabilityLookupRequiresActiveAccessDeviceAndAllowedReadCaller() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-capability", fingerprint('a'))).andExpect(status().isCreated());
        jdbc.update("UPDATE device_registry SET device_type = 'ACCESS', status = 'ACTIVE' "
                + "WHERE tenant_id = ? AND terminal_id = ?", "school-a", "terminal-capability");
        jdbc.update("INSERT INTO device_access_capability (tenant_id, terminal_id, supported_power_loss_modes, "
                        + "supported_fire_interfaces, osdp_secure_channel_supported, osdp_secure_channel_enforced, "
                        + "controller_link_protection_verified, firmware_attested, "
                        + "firmware_consistent_across_master_slave, device_white_listed, "
                        + "national_crypto_credential_chain_verified, verified) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                "school-a", "terminal-capability", "POWER_FAILS_OPEN,POWER_FAILS_SECURE",
                "DRY_CONTACT,FIRE_SIGNAL_INPUT", false, false, false, false, false, false, false, false);
        String path = "/api/device/internal/v1/tenants/school-a/devices/terminal-capability/access-capability";

        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a", "wrong-client",
                        "onecard.device.registry.read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-b",
                        "onecard-transaction-to-device", "onecard.device.registry.read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a",
                        "onecard-transaction-to-device", "onecard.device.registry.read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tenantId").value("school-a"))
                .andExpect(jsonPath("$.data.deviceId").value("terminal-capability"))
                .andExpect(jsonPath("$.data.verified").value(false))
                .andExpect(jsonPath("$.data.supportedPowerLossModes.length()").value(2));
    }

    @Test
    void recordsCapabilityDeclarationsOnlyForTheAuthorizedTenantBoundAssessor() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        String terminalId = "terminal-capability-write";
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration(terminalId, fingerprint('2'))).andExpect(status().isCreated());
        jdbc.update("UPDATE device_registry SET device_type = 'ACCESS' WHERE tenant_id = ? AND terminal_id = ?",
                "school-a", terminalId);
        String path = "/api/device/management/v1/tenants/school-a/devices/" + terminalId + "/access-capability";
        String declaration = "{\"controllerModel\":null,\"firmwareVersion\":null,\"protocol\":null,"
                + "\"commMethod\":null,\"readerProtocol\":null,\"localCapacity\":null,"
                + "\"offlineEventCapacity\":null,\"maxOfflineCacheTtlSeconds\":null,"
                + "\"supportedPowerLossModes\":[],\"supportedFireInterfaces\":[],"
                + "\"masterSlaveGroupId\":null,\"controllerLinkProtection\":null,"
                + "\"osdpSecureChannelCipher\":null,\"capabilityEvidenceReference\":null,"
                + "\"verificationProfileReference\":null,\"osdpSecureChannelSupported\":false,"
                + "\"osdpSecureChannelEnforced\":false,\"controllerLinkProtectionVerified\":false,"
                + "\"firmwareAttested\":false,\"firmwareConsistentAcrossMasterSlave\":false,"
                + "\"deviceWhiteListed\":false,\"nationalCryptoCredentialChainVerified\":false,"
                + "\"verified\":false}";

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
                        .header("Authorization", managementToken).contentType(MediaType.APPLICATION_JSON)
                        .content(declaration))
                .andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
                        .header("Authorization", bearer(token("school-b", "device-capability-assessor",
                                "onecard.device.access-capability.manage")))
                        .contentType(MediaType.APPLICATION_JSON).content(declaration))
                .andExpect(status().isForbidden());
        String assessorToken = bearer(token("school-a", "device-capability-assessor",
                "onecard.device.access-capability.manage"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
                        .header("Authorization", assessorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(declaration.replace("\"verified\":false", "\"verified\":true")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
                        .header("Authorization", assessorToken)
                        .contentType(MediaType.APPLICATION_JSON).content(declaration))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(false))
                .andExpect(jsonPath("$.data.tenantId").value("school-a"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_access_capability WHERE tenant_id = ? "
                + "AND terminal_id = ?", Integer.class, "school-a", terminalId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT action FROM device_audit_event WHERE tenant_id = ? "
                + "AND terminal_id = ? ORDER BY create_time DESC LIMIT 1", String.class,
                "school-a", terminalId)).isEqualTo("DEVICE_ACCESS_CAPABILITY_RECORDED");
    }

    @Test
    void concurrentVerifiedMembersCannotPublishDifferentFirmwareInOneMasterSlaveGroup() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        String assessorToken = bearer(token("school-a", "device-capability-assessor",
                "onecard.device.access-capability.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("controller-master", fingerprint('3'))).andExpect(status().isCreated());
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("controller-slave", fingerprint('4'))).andExpect(status().isCreated());
        jdbc.update("UPDATE device_registry SET device_type = 'ACCESS' WHERE tenant_id = ? "
                + "AND terminal_id IN (?, ?)", "school-a", "controller-master", "controller-slave");

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = List.of(
                    executor.submit(() -> submitVerifiedCapability(assessorToken, "controller-master", "firmware-1",
                            ready, start)),
                    executor.submit(() -> submitVerifiedCapability(assessorToken, "controller-slave", "firmware-2",
                            ready, start)));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Integer> statuses = List.of(results.get(0).get(10, TimeUnit.SECONDS),
                    results.get(1).get(10, TimeUnit.SECONDS));

            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        }

        String winner = jdbc.queryForObject("SELECT terminal_id FROM device_access_capability "
                + "WHERE tenant_id = ? AND master_slave_group_id = ?", String.class,
                "school-a", "master-slave-1");
        String firmwareVersion = jdbc.queryForObject("SELECT firmware_version FROM device_access_capability "
                + "WHERE tenant_id = ? AND terminal_id = ?", String.class, "school-a", winner);
        String otherController = "controller-master".equals(winner) ? "controller-slave" : "controller-master";
        String matchingPath = "/api/device/management/v1/tenants/school-a/devices/" + otherController
                + "/access-capability";
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(matchingPath)
                        .header("Authorization", assessorToken)
                        .contentType(MediaType.APPLICATION_JSON).content(verifiedCapability(firmwareVersion)))
                .andExpect(status().isOk());

        String changedPath = "/api/device/management/v1/tenants/school-a/devices/" + winner
                + "/access-capability";
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(changedPath)
                        .header("Authorization", assessorToken)
                        .contentType(MediaType.APPLICATION_JSON).content(verifiedCapability("firmware-3")))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT firmware_version) FROM device_access_capability "
                + "WHERE tenant_id = ? AND master_slave_group_id = ?", Integer.class,
                "school-a", "master-slave-1")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_access_capability "
                + "WHERE tenant_id = ? AND master_slave_group_id = ?", Integer.class,
                "school-a", "master-slave-1")).isEqualTo(2);
    }

    private int submitVerifiedCapability(String authorization, String terminalId, String firmwareVersion,
            CountDownLatch ready, CountDownLatch start) throws Exception {
        String path = "/api/device/management/v1/tenants/school-a/devices/" + terminalId + "/access-capability";
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Start gate timed out");
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifiedCapability(firmwareVersion)))
                .andReturn().getResponse().getStatus();
    }

    private static String verifiedCapability(String firmwareVersion) {
        return "{\"controllerModel\":\"controller-model\",\"firmwareVersion\":\"" + firmwareVersion
                + "\",\"protocol\":\"HTTPS_JSON\",\"commMethod\":\"IP\",\"readerProtocol\":\"OSDP\","
                + "\"localCapacity\":150,\"offlineEventCapacity\":1000,\"maxOfflineCacheTtlSeconds\":600,"
                + "\"supportedPowerLossModes\":[\"POWER_FAILS_OPEN\",\"POWER_FAILS_SECURE\"],"
                + "\"supportedFireInterfaces\":[\"DRY_CONTACT\",\"FIRE_SIGNAL_INPUT\"],"
                + "\"masterSlaveGroupId\":\"master-slave-1\","
                + "\"controllerLinkProtection\":\"TLS_AES_256_GCM_SHA384\","
                + "\"osdpSecureChannelCipher\":\"AES-128\","
                + "\"capabilityEvidenceReference\":\"evidence-1\","
                + "\"verificationProfileReference\":\"profile-1\","
                + "\"osdpSecureChannelSupported\":true,\"osdpSecureChannelEnforced\":true,"
                + "\"controllerLinkProtectionVerified\":true,\"firmwareAttested\":true,"
                + "\"firmwareConsistentAcrossMasterSlave\":true,\"deviceWhiteListed\":true,"
                + "\"nationalCryptoCredentialChainVerified\":false,\"verified\":true}";
    }

    @Test
    void managementLookupRequiresTheProvisioningScopeAndMatchingTenant() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-managed-read", fingerprint('7'))).andExpect(status().isCreated());
        String path = "/api/device/management/v1/tenants/school-a/devices/terminal-managed-read";

        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a", "wrong-client",
                        "onecard.device.registry.manage"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-b", "device-provisioner",
                        "onecard.device.registry.manage"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", managementToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.terminalId").value("terminal-managed-read"))
                .andExpect(jsonPath("$.data.certificateSerialNumber").doesNotExist());
    }

    @Test
    void returnsNotFoundForUnknownDeviceInAuthorizedTenant() throws Exception {
        mockMvc.perform(get("/api/device/internal/v1/tenants/school-a/devices/missing")
                        .header("Authorization", bearer(token("school-a", "onecard-transaction-to-device",
                                "onecard.device.registry.read"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void createsAndReplaysManagementCommandWithStableVersionAndIdempotency() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        String terminalId = "terminal-command-create";
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration(terminalId, fingerprint('9'))).andExpect(status().isCreated());
        jdbc.update("UPDATE device_registry SET status = 'ACTIVE' WHERE tenant_id = ? AND terminal_id = ?",
                "school-a", terminalId);
        String path = "/api/device/management/v1/tenants/school-a/devices/" + terminalId + "/commands";
        String body = "{\"commandType\":\"SYNC_CLOCK\",\"expiresAt\":\""
                + Instant.now().plusSeconds(300) + "\",\"payload\":{\"epoch\":1}}";
        mockMvc.perform(post(path).header("Authorization", bearer(token("school-a", "device-provisioner",
                        "onecard.device.registry.read")))
                        .header("Idempotency-Key", "command-create-001")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path).header("Authorization", bearer(token("school-b", "device-provisioner",
                        "onecard.device.registry.manage")))
                        .header("Idempotency-Key", "command-create-001")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        MockHttpServletRequestBuilder create = post(path).header("Authorization", managementToken)
                .header("Idempotency-Key", "command-create-001")
                .contentType(MediaType.APPLICATION_JSON).content(body);

        mockMvc.perform(create).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.commandVersion").value(1))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.payloadDigest").isString())
                .andExpect(jsonPath("$.data.payload").doesNotExist());
        String commandId = jdbc.queryForObject("SELECT command_id FROM device_command "
                + "WHERE tenant_id = ? AND terminal_id = ? AND idempotency_key = ?",
                String.class, "school-a", terminalId, "command-create-001");

        mockMvc.perform(create).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commandId").value(commandId))
                .andExpect(jsonPath("$.data.commandVersion").value(1));

        mockMvc.perform(post(path).header("Authorization", managementToken)
                        .header("Idempotency-Key", "command-create-002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"epoch\":1", "\"epoch\":2")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.commandVersion").value(2));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_command WHERE tenant_id = ? AND terminal_id = ?",
                Integer.class, "school-a", terminalId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT next_command_version FROM device_command_sequence "
                + "WHERE tenant_id = ? AND terminal_id = ?", Long.class, "school-a", terminalId)).isEqualTo(3L);

        mockMvc.perform(post(path).header("Authorization", managementToken)
                        .header("Idempotency-Key", "command-create-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"epoch\":1", "\"epoch\":2")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        mockMvc.perform(post(path).header("Authorization", managementToken)
                        .header("Idempotency-Key", "command-create-shadow")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"commandType\":\"SYNC_CLOCK\",",
                                "\"commandType\":\"SYNC_CLOCK\",\"expectedShadowVersion\":0,")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.commandVersion").value(3))
                .andExpect(jsonPath("$.data.expectedShadowVersion").value(0));
        mockMvc.perform(post(path).header("Authorization", managementToken)
                        .header("Idempotency-Key", "command-create-shadow-stale")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"commandType\":\"SYNC_CLOCK\",",
                                "\"commandType\":\"SYNC_CLOCK\",\"expectedShadowVersion\":1,")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_SHADOW_CONFLICT"));
    }

    @Test
    void managesDesiredShadowWithVersionGuardAndIdempotency() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        String terminalId = "terminal-shadow-management";
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration(terminalId, fingerprint('8'))).andExpect(status().isCreated());
        String basePath = "/api/device/management/v1/tenants/school-a/devices/" + terminalId + "/shadow";

        mockMvc.perform(get(basePath).header("Authorization", managementToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.desiredVersion").value(0))
                .andExpect(jsonPath("$.data.desiredState").isEmpty())
                .andExpect(jsonPath("$.data.reportedVersion").value(0));
        mockMvc.perform(get(basePath).header("Authorization", bearer(token("school-a", "device-provisioner",
                        "onecard.device.registry.read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(basePath).header("Authorization", bearer(token("school-b", "device-provisioner",
                        "onecard.device.registry.manage"))))
                .andExpect(status().isForbidden());

        String requestBody = "{\"expectedVersion\":0,\"desiredState\":{\"brightness\":70}}";
        MockHttpServletRequestBuilder update = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put(basePath + "/desired").header("Authorization", managementToken)
                .header("Idempotency-Key", "shadow-desired-001")
                .contentType(MediaType.APPLICATION_JSON).content(requestBody);
        mockMvc.perform(update).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.desiredVersion").value(1))
                .andExpect(jsonPath("$.data.desiredState.brightness").value(70));
        mockMvc.perform(update).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.desiredVersion").value(1));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put(basePath + "/desired").header("Authorization", managementToken)
                        .header("Idempotency-Key", "shadow-desired-stale")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":0,\"desiredState\":{\"brightness\":50}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_SHADOW_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM device_shadow_operation "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, "school-a", terminalId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT desired_version FROM device_shadow "
                        + "WHERE tenant_id = ? AND terminal_id = ?", Long.class, "school-a", terminalId))
                .isEqualTo(1L);
    }

    @Test
    void connectionLookupRequiresTheManagementScopeAndTenantBinding() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration("terminal-connection-read", fingerprint('7'))).andExpect(status().isCreated());
        String path = "/api/device/management/v1/tenants/school-a/devices/terminal-connection-read/connection";

        mockMvc.perform(get(path).header("Authorization", managementToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deviceStatus").value("REGISTERED"))
                .andExpect(jsonPath("$.data.connectionStatus").value("UNKNOWN"));
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a", "device-provisioner",
                        "onecard.device.registry.read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-b", "device-provisioner",
                        "onecard.device.registry.manage"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void commandDeliveryHistoryIsOrderedScopedAndOmitsRawPayloads() throws Exception {
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        String terminalId = "terminal-command-history";
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration(terminalId, fingerprint('8'))).andExpect(status().isCreated());

        UUID commandId = UUID.fromString("68df3f09-cb09-4794-824f-31c4a808a7a1");
        Instant now = Instant.now();
        jdbc.update("INSERT INTO device_command (tenant_id, terminal_id, command_id, idempotency_key, command_type, "
                        + "command_version, expires_at, payload_digest, payload_json, status, created_by, request_digest, "
                        + "acknowledgement_result, acknowledgement_digest, acknowledgement_payload_json, "
                        + "delivery_attempts, create_time, update_time) "
                        + "VALUES (?, ?, ?, 'history-command-key', 'SYNC_CLOCK', 1, ?, ?, ?, 'ACKNOWLEDGED', "
                        + "'device-provisioner', ?, 'APPLIED', ?, ?, 2, ?, ?)",
                "school-a", terminalId, commandId.toString(), java.sql.Timestamp.from(now.plusSeconds(300)),
                "a".repeat(64), "{\"private\":\"command-payload\"}", "b".repeat(64), "c".repeat(64),
                "{\"private\":\"ack-payload\"}", java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
        jdbc.update("INSERT INTO device_command_delivery (tenant_id, terminal_id, command_id, attempt_number, "
                        + "delivery_status, lease_until, failure_type, create_time, update_time) "
                        + "VALUES (?, ?, ?, 1, 'RETRY_WAIT', ?, 'ACK_TIMEOUT', ?, ?)",
                "school-a", terminalId, commandId.toString(), java.sql.Timestamp.from(now.minusSeconds(2)),
                java.sql.Timestamp.from(now.minusSeconds(10)), java.sql.Timestamp.from(now.minusSeconds(2)));
        jdbc.update("INSERT INTO device_command_delivery (tenant_id, terminal_id, command_id, attempt_number, "
                        + "delivery_status, lease_until, response_digest, create_time, update_time) "
                        + "VALUES (?, ?, ?, 2, 'ACKNOWLEDGED', ?, ?, ?, ?)",
                "school-a", terminalId, commandId.toString(), java.sql.Timestamp.from(now.minusSeconds(1)),
                "c".repeat(64), java.sql.Timestamp.from(now.minusSeconds(5)), java.sql.Timestamp.from(now.minusSeconds(1)));

        String path = "/api/device/management/v1/tenants/school-a/devices/" + terminalId
                + "/commands/" + commandId + "/deliveries";
        mockMvc.perform(get(path).header("Authorization", managementToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].attemptNumber").value(1))
                .andExpect(jsonPath("$.data[0].deliveryStatus").value("RETRY_WAIT"))
                .andExpect(jsonPath("$.data[0].failureType").value("ACK_TIMEOUT"))
                .andExpect(jsonPath("$.data[1].attemptNumber").value(2))
                .andExpect(jsonPath("$.data[1].deliveryStatus").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.data[1].responseDigest").value("c".repeat(64)))
                .andExpect(jsonPath("$..payloadJson").doesNotExist())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private"))));

        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/terminal-other"
                        + "/commands/" + commandId + "/deliveries")
                        .header("Authorization", managementToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-a", "device-provisioner",
                        "onecard.device.registry.read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-b", "device-provisioner",
                        "onecard.device.registry.manage"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void auditEventsArePagedScopedFilteredAndOmitDetails() throws Exception {
        String terminalId = "terminal-audit-query";
        String managementToken = bearer(token("school-a", "device-provisioner", "onecard.device.registry.manage"));
        register("/api/device/management/v1/tenants/school-a/devices", managementToken,
                registration(terminalId, fingerprint('9'))).andExpect(status().isCreated());
        jdbc.update("DELETE FROM device_audit_event WHERE tenant_id = ? AND terminal_id = ?", "school-a", terminalId);

        Instant first = Instant.parse("2026-11-29T10:00:00Z");
        Instant second = first.plusSeconds(60);
        Instant third = second;
        insertAuditEvent("00000000-0000-0000-0000-000000000001", terminalId, "DEVICE_SUSPENDED", "SUSPENDED",
                "a".repeat(32), first, "{\"reasonCode\":\"MAINTENANCE\"}");
        insertAuditEvent("00000000-0000-0000-0000-000000000002", terminalId, "DEVICE_COMMAND_CREATED", "PENDING",
                "b".repeat(32), second, "{\"commandId\":\"command_audit_001\","
                        + "\"private\":\"secret-audit-details\"}");
        insertAuditEvent("00000000-0000-0000-0000-000000000003", terminalId, "DEVICE_SHADOW_REPORTED", "ACCEPTED",
                "c".repeat(32), third, "{\"eventId\":\"event-audit-001\",\"localSeqNo\":42}");

        String path = "/api/device/management/v1/tenants/school-a/devices/" + terminalId + "/audit-events";
        mockMvc.perform(get(path).header("Authorization", managementToken).queryParam("page", "1")
                        .queryParam("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].auditEventId")
                        .value("00000000-0000-0000-0000-000000000003"))
                .andExpect(jsonPath("$.data.items[0].action").value("DEVICE_SHADOW_REPORTED"))
                .andExpect(jsonPath("$.data.items[0].referenceType").value("EVENT"))
                .andExpect(jsonPath("$.data.items[0].referenceId").value("event-audit-001"))
                .andExpect(jsonPath("$.data.items[0].localSeqNo").value(42))
                .andExpect(jsonPath("$.data.items[1].auditEventId")
                        .value("00000000-0000-0000-0000-000000000002"))
                .andExpect(jsonPath("$.data.items[1].traceId").value("b".repeat(32)))
                .andExpect(jsonPath("$.data.items[1].referenceType").value("COMMAND"))
                .andExpect(jsonPath("$.data.items[1].referenceId").value("command_audit_001"))
                .andExpect(jsonPath("$.data.items[0].details").doesNotExist())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret-audit-details"))));

        mockMvc.perform(get(path).header("Authorization", managementToken).queryParam("page", "1")
                        .queryParam("size", "25").queryParam("action", "DEVICE_COMMAND_CREATED")
                        .queryParam("outcome", "PENDING").queryParam("traceId", "b".repeat(32))
                        .queryParam("referenceId", "command_audit_001")
                        .queryParam("fromTime", second.toString()).queryParam("toTime", third.plusSeconds(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].auditEventId")
                        .value("00000000-0000-0000-0000-000000000002"));

        mockMvc.perform(get(path).header("Authorization", managementToken).queryParam("page", "2")
                        .queryParam("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].auditEventId")
                        .value("00000000-0000-0000-0000-000000000001"))
                .andExpect(jsonPath("$.data.items[0].reasonCode").value("MAINTENANCE"));
        mockMvc.perform(get(path).header("Authorization", managementToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(50))
                .andExpect(jsonPath("$.data.total").value(3));

        mockMvc.perform(get(path).header("Authorization", managementToken).queryParam("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get(path).header("Authorization", managementToken)
                        .queryParam("fromTime", second.toString()).queryParam("toTime", second.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/not-registered/audit-events")
                        .header("Authorization", managementToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get(path).header("Authorization", bearer(token("school-b", "device-provisioner",
                        "onecard.device.registry.manage"))))
                .andExpect(status().isForbidden());
    }

    private void insertAuditEvent(String auditEventId, String terminalId, String action, String outcome,
            String traceId, Instant createdAt, String details) {
        jdbc.update("INSERT INTO device_audit_event (audit_event_id, tenant_id, terminal_id, actor_client_id, "
                        + "action, outcome, trace_id, details, create_time, update_time) "
                        + "VALUES (?, 'school-a', ?, 'device-provisioner', ?, ?, ?, ?, ?, ?)",
                auditEventId, terminalId, action, outcome, traceId, details,
                java.sql.Timestamp.from(createdAt), java.sql.Timestamp.from(createdAt));
    }

    private org.springframework.test.web.servlet.ResultActions register(String path, String authorization, String body)
            throws Exception {
        MockHttpServletRequestBuilder request = post(path).header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return mockMvc.perform(request);
    }

    private static String registration(String terminalId, String certificateFingerprint) {
        return "{\"terminalId\":\"" + terminalId + "\",\"deviceType\":\"CONSUMPTION\","
                + "\"protocol\":\"HTTP_JSON\",\"certificateFingerprint\":\"" + certificateFingerprint
                + "\",\"certificateSerialNumber\":\"01A4F0\","
                + "\"certificateNotAfter\":\"2030-11-27T00:00:00Z\"}";
    }

    private static String fingerprint(char value) {
        return String.valueOf(value).repeat(64);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String token(String tenantId, String clientId, String scope) {
        return token(tenantId, clientId, scope, ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(60));
    }

    private static String token(String tenantId, String clientId, String scope, String issuer,
            String audience, KeyPair keyPair, Instant expiresAt) {
        try {
            RSAKey signingJwk = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                    .privateKey(keyPair.getPrivate()).keyID(KEY_ID).build();
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(issuer).subject(clientId)
                    .audience(audience).issueTime(Date.from(now)).expirationTime(Date.from(expiresAt))
                    .claim("azp", clientId).claim("tenant_id", tenantId).claim("scope", scope).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
            jwt.sign(new RSASSASigner(signingJwk));
            return jwt.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to sign device registry test token", exception);
        }
    }

    private static String browserAdminToken(String tenantId) {
        try {
            RSAKey signingJwk = new RSAKey.Builder((RSAPublicKey) SIGNING_KEY.getPublic())
                    .privateKey(SIGNING_KEY.getPrivate()).keyID(KEY_ID).build();
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject("local-admin")
                    .audience(AUDIENCE).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
                    .claim("azp", "onecard-browser").claim("tenant_id", tenantId)
                    .claim("realm_access", java.util.Map.of("roles", List.of("onecard-admin"))).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
            jwt.sign(new RSASSASigner(signingJwk));
            return jwt.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to sign browser-admin device test token", exception);
        }
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create device registry test key", exception);
        }
    }

    private static final class JwksServer implements AutoCloseable {
        private final HttpServer server;

        private JwksServer() {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                RSAKey publicJwk = new RSAKey.Builder((RSAPublicKey) SIGNING_KEY.getPublic()).keyID(KEY_ID).build();
                byte[] body = new JWKSet(publicJwk).toString().getBytes(StandardCharsets.UTF_8);
                server.createContext("/jwks", exchange -> {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    try (var response = exchange.getResponseBody()) {
                        response.write(body);
                    }
                });
                server.start();
            } catch (IOException exception) {
                throw new IllegalStateException("Unable to start device registry test JWKS endpoint", exception);
            }
        }

        private String uri() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/jwks";
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
