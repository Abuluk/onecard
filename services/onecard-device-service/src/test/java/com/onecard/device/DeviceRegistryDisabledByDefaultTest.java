package com.onecard.device;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;

@SpringBootTest(properties = {
        "onecard.security.issuer-uri=http://issuer.test/realms/onecard-dev",
        "onecard.security.audience=onecard-device-service",
        "onecard.security.callers.registry-manage=device-provisioner",
        "onecard.security.callers.registry-read=onecard-transaction-to-device"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeviceRegistryDisabledByDefaultTest {

    private static final String ISSUER = "http://issuer.test/realms/onecard-dev";
    private static final String AUDIENCE = "onecard-device-service";
    private static final String KEY_ID = "disabled-device-test-key";
    private static final KeyPair SIGNING_KEY = generateKeyPair();
    private static final JwksServer JWKS_SERVER = new JwksServer();

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void jwksProperty(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", JWKS_SERVER::uri);
    }

    @AfterAll
    static void closeJwksServer() {
        JWKS_SERVER.close();
    }

    @Test
    void managementAndInternalRegistryRoutesAreDeniedWhenFeatureFlagsAreUnset() throws Exception {
        String body = "{\"terminalId\":\"terminal-disabled\",\"deviceType\":\"CONSUMPTION\","
                + "\"protocol\":\"HTTP_JSON\",\"certificateFingerprint\":\"" + "a".repeat(64)
                + "\",\"certificateSerialNumber\":\"01A4F0\","
                + "\"certificateNotAfter\":\"2030-11-27T00:00:00Z\"}";

        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices")
                        .header("Authorization", "Bearer " + token("device-provisioner",
                                "onecard.device.registry.manage"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/device/internal/v1/tenants/school-a/devices/terminal-disabled")
                        .header("Authorization", "Bearer " + token("onecard-transaction-to-device",
                                "onecard.device.registry.read")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-disabled/suspend")
                        .header("Authorization", "Bearer " + token("device-provisioner",
                                "onecard.device.registry.manage"))
                        .header("Idempotency-Key", "suspend-disabled-device")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-disabled/revoke")
                        .header("Authorization", "Bearer " + token("device-provisioner",
                                "onecard.device.registry.manage"))
                        .header("Idempotency-Key", "revoke-disabled-device")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\":\"OTHER\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-disabled/certificate-rotation")
                        .header("Authorization", "Bearer " + token("device-provisioner",
                                "onecard.device.registry.manage"))
                        .header("Idempotency-Key", "rotate-disabled-device")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"certificateFingerprint\":\"" + "b".repeat(64)
                                + "\",\"certificateSerialNumber\":\"01A4F0\","
                                + "\"certificateNotAfter\":\"2030-11-27T00:00:00Z\","
                                + "\"reasonCode\":\"MAINTENANCE\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/device/management/v1/tenants/school-a/devices/terminal-disabled/commands")
                        .header("Authorization", "Bearer " + token("device-provisioner",
                                "onecard.device.registry.manage"))
                        .header("Idempotency-Key", "command-disabled-device")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commandType\":\"SYNC_CLOCK\","
                                + "\"expiresAt\":\"2030-11-27T00:00:00Z\",\"payload\":{}}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/device/management/v1/tenants/school-a/devices/terminal-disabled/commands/"
                        + "ae8772ae-ce60-490f-b1db-26c90220bcfd/deliveries")
                        .header("Authorization", "Bearer " + token("device-provisioner",
                                "onecard.device.registry.manage")))
                .andExpect(status().isForbidden());
    }

    private static String token(String clientId, String scope) {
        try {
            RSAKey signingJwk = new RSAKey.Builder((RSAPublicKey) SIGNING_KEY.getPublic())
                    .privateKey(SIGNING_KEY.getPrivate()).keyID(KEY_ID).build();
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(clientId)
                    .audience(AUDIENCE).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
                    .claim("azp", clientId).claim("tenant_id", "school-a").claim("scope", scope).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
            jwt.sign(new RSASSASigner(signingJwk));
            return jwt.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to sign disabled-route test token", exception);
        }
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create disabled-route test key", exception);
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
                throw new IllegalStateException("Unable to start disabled-route test JWKS endpoint", exception);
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
