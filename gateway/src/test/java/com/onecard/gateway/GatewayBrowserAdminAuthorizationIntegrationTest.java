package com.onecard.gateway;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=19082",
        "onecard.security.test-routes.enabled=false",
        "onecard.gateway.review.enabled=false",
        "onecard.rate-limit.enabled=false",
        "spring.cloud.nacos.config.enabled=false",
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.cloud.discovery.enabled=false"
})
@ActiveProfiles("dev")
class GatewayBrowserAdminAuthorizationIntegrationTest {
    private static final String ISSUER = "http://issuer.test/realms/onecard-dev";
    private static final String KEY_ID = "browser-admin-policy-test";
    private static final KeyPair SIGNING_KEY = generateKeyPair();
    private static final HttpServer JWKS_SERVER = startJwksServer();
    private static final HttpServer UPSTREAM_SERVER = startUpstreamServer();

    @LocalServerPort
    private int serverPort;

    @Autowired
    private org.springframework.core.env.Environment environment;

    @DynamicPropertySource
    static void gatewayProperties(DynamicPropertyRegistry registry) {
        registry.add("onecard.security.issuer-uri", () -> ISSUER);
        registry.add("onecard.security.audience", () -> "onecard-api");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + JWKS_SERVER.getAddress().getPort() + "/jwks");
        String upstream = "http://127.0.0.1:" + UPSTREAM_SERVER.getAddress().getPort();
        String[] paths = {"/api/account/**", "/api/transactions/**", "/api/payments/**", "/api/clearing/**", "/api/access/**",
                "/api/device/management/**", "/api/risk/**"};
        for (int index = 0; index < paths.length; index++) {
            int routeIndex = index;
            registry.add("spring.cloud.gateway.server.webflux.routes[" + routeIndex + "].id",
                    () -> "browser-admin-test-" + routeIndex);
            registry.add("spring.cloud.gateway.server.webflux.routes[" + routeIndex + "].uri", () -> upstream);
            registry.add("spring.cloud.gateway.server.webflux.routes[" + routeIndex + "].predicates[0]",
                    () -> "Path=" + paths[routeIndex]);
        }
    }

    @AfterAll
    static void stopServers() {
        JWKS_SERVER.stop(0);
        UPSTREAM_SERVER.stop(0);
    }

    @Test
    void onlyTheAdministratorRoleCanUseBrowserAdminRoutes() {
        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + serverPort)
                .build();
        String admin = token("onecard-admin");
        String user = token("onecard-user");

        assertThat(environment.acceptsProfiles(org.springframework.core.env.Profiles.of("dev"))).isTrue();
        client.get().uri("/api/account/v1/admin/accounts").headers(headers -> headers.setBearerAuth(admin))
                .exchange().expectStatus().isOk();
        client.get().uri("/api/account/v1/admin/accounts/11111111-1111-4111-8111-111111111111/cards")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.post().uri("/api/account/v1/admin/accounts/11111111-1111-4111-8111-111111111111/cards")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.post().uri("/api/account/v1/admin/accounts/11111111-1111-4111-8111-111111111111/reservations")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.post().uri("/api/account/v1/admin/reservations/11111111-1111-4111-8111-111111111111/releases")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.get().uri("/api/payments/v1/admin/refunds").headers(headers -> headers.setBearerAuth(admin))
                .exchange().expectStatus().isOk();
        client.get().uri("/api/payments/v1/admin/payments").headers(headers -> headers.setBearerAuth(admin))
                .exchange().expectStatus().isOk();
        client.post().uri("/api/transactions/v1/admin/transactions/op-1/reversals")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.get().uri("/api/transactions/v1/admin/vouchers/campaigns")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.get().uri("/api/transactions/v1/admin/vouchers/approvals")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.post().uri("/api/transactions/v1/admin/vouchers/campaigns")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.post().uri("/api/transactions/v1/admin/vouchers/approvals/approval-1/decisions")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.patch().uri("/api/transactions/v1/admin/vouchers/campaigns/campaign-1/status")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.get().uri("/api/account/v1/me/service-requests")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isOk();
        client.post().uri("/api/account/v1/me/service-requests")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isOk();
        client.get().uri("/api/account/v1/me/cards")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isOk();
        client.patch().uri("/api/account/v1/me/cards/card-1/status")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isOk();
        client.get().uri("/api/access/management/v1/tenants/default/doors")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.get().uri("/api/access/management/v1/tenants/default/door-policy-audit-records")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.get().uri("/api/device/management/v1/tenants/default/devices/terminal-1")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();
        client.get().uri("/api/device/management/v1/tenants/default/devices/terminal-1/cards/"
                        + "22222222-2222-4222-8222-222222222222/offline-policy")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isOk();

        client.get().uri("/api/account/v1/admin/accounts").headers(headers -> headers.setBearerAuth(user))
                .exchange().expectStatus().isForbidden();
        client.get().uri("/api/account/v1/admin/accounts/11111111-1111-4111-8111-111111111111/cards")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.post().uri("/api/account/v1/admin/accounts/11111111-1111-4111-8111-111111111111/cards")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.post().uri("/api/account/v1/admin/accounts/11111111-1111-4111-8111-111111111111/reservations")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.post().uri("/api/account/v1/admin/reservations/11111111-1111-4111-8111-111111111111/releases")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/payments/v1/admin/refunds").headers(headers -> headers.setBearerAuth(user))
                .exchange().expectStatus().isForbidden();
        client.get().uri("/api/payments/v1/admin/payments").headers(headers -> headers.setBearerAuth(user))
                .exchange().expectStatus().isForbidden();
        client.post().uri("/api/transactions/v1/admin/transactions/op-1/reversals")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/transactions/v1/admin/vouchers/campaigns")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/transactions/v1/admin/vouchers/approvals")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.post().uri("/api/transactions/v1/admin/vouchers/campaigns")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.post().uri("/api/transactions/v1/admin/vouchers/approvals/approval-1/decisions")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.patch().uri("/api/transactions/v1/admin/vouchers/campaigns/campaign-1/status")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/account/v1/me/service-requests")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isForbidden();
        client.post().uri("/api/account/v1/me/service-requests")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/account/v1/me/cards")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isForbidden();
        client.patch().uri("/api/account/v1/me/cards/card-1/status")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/access/management/v1/tenants/default/doors")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/access/management/v1/tenants/default/door-policy-audit-records")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/device/management/v1/tenants/default/devices/terminal-1")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/device/management/v1/tenants/default/devices/terminal-1/cards/"
                        + "22222222-2222-4222-8222-222222222222/offline-policy")
                .headers(headers -> headers.setBearerAuth(user)).exchange().expectStatus().isForbidden();
        client.get().uri("/api/account/internal/v1/accounts")
                .headers(headers -> headers.setBearerAuth(admin)).exchange().expectStatus().isForbidden();
    }

    @Test
    void letsAuditorsOpenReconciliationBatchesWithoutGrantingAdministratorOperations() {
        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + serverPort)
                .build();
        String auditor = token("onecard-auditor");
        String batches = "/api/clearing/v1/admin/reconciliation-batches";
        String difference = batches + "/import-1/differences/difference-1";

        client.get().uri(batches).headers(headers -> headers.setBearerAuth(auditor))
                .exchange().expectStatus().isOk();
        client.get().uri(batches).headers(headers -> headers.setBearerAuth(token("onecard-admin")))
                .exchange().expectStatus().isOk();
        client.get().uri(batches).headers(headers -> headers.setBearerAuth(token("onecard-user")))
                .exchange().expectStatus().isForbidden();
        client.post().uri(difference + "/review").headers(headers -> headers.setBearerAuth(auditor))
                .exchange().expectStatus().isOk();
        client.post().uri(difference + "/approval").headers(headers -> headers.setBearerAuth(auditor))
                .exchange().expectStatus().isForbidden();
        client.get().uri("/api/clearing/v1/admin/merchants").headers(headers -> headers.setBearerAuth(auditor))
                .exchange().expectStatus().isForbidden();
    }

    @Test
    void exposesOnlyRoleBoundPortalRiskRoutes() {
        WebTestClient client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + serverPort).build();
        String user = token("onecard-user");
        String admin = token("onecard-admin");
        client.get().uri("/api/risk/v1/me/limits").headers(headers -> headers.setBearerAuth(user))
                .exchange().expectStatus().isOk();
        client.get().uri("/api/risk/v1/me/limits").headers(headers -> headers.setBearerAuth(admin))
                .exchange().expectStatus().isForbidden();
        client.get().uri("/api/risk/v1/admin/blacklist").headers(headers -> headers.setBearerAuth(user))
                .exchange().expectStatus().isForbidden();
        client.post().uri("/api/risk/v1/admin/blacklist").headers(headers -> headers.setBearerAuth(admin))
                .exchange().expectStatus().isOk();
        client.get().uri("/api/risk/v1/admin/rules").headers(headers -> headers.setBearerAuth(admin))
                .exchange().expectStatus().isOk();
        client.post().uri("/api/risk/internal/v2/rules").headers(headers -> headers.setBearerAuth(admin))
                .exchange().expectStatus().isForbidden();
    }

    private static HttpServer startJwksServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            RSAKey publicKey = new RSAKey.Builder((RSAPublicKey) SIGNING_KEY.getPublic()).keyID(KEY_ID).build();
            byte[] body = new JWKSet(publicKey).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/jwks", exchange -> {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to start the JWKS test server", exception);
        }
    }

    private static HttpServer startUpstreamServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] body = "{\"code\":\"SUCCESS\",\"message\":\"ok\",\"data\":{}}"
                    .getBytes(StandardCharsets.UTF_8);
            server.createContext("/", exchange -> {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to start the Gateway upstream test server", exception);
        }
    }

    private static String token(String role) {
        try {
            RSAKey signingJwk = new RSAKey.Builder((RSAPublicKey) SIGNING_KEY.getPublic())
                    .privateKey(SIGNING_KEY.getPrivate()).keyID(KEY_ID).build();
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject("admin-user")
                    .audience("onecard-api").issueTime(java.util.Date.from(now))
                    .expirationTime(java.util.Date.from(now.plusSeconds(120)))
                    .claim("realm_access", Map.of("roles", List.of(role))).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
            jwt.sign(new RSASSASigner(signingJwk));
            return jwt.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to sign the browser admin test token", exception);
        }
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create the Gateway test signing key", exception);
        }
    }
}
