package com.onecard.risk.service;

import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskTransactionMode;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "ONECARD_RISK_REAL_ACCOUNT_IT_ENABLED", matches = "true")
class AccountStatusKeycloakIntegrationTest {
    @Autowired private AccountCardStatusService statusService;
    @Autowired private RiskDecisionService riskService;
    @Autowired private ObjectMapper json;
    private final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void downstreamProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.cloud.openfeign.oauth2.enabled", () -> true);
        properties.add("spring.cloud.openfeign.oauth2.clientRegistrationId", () -> "onecard-account-service");
        properties.add("spring.cloud.openfeign.client.config.onecard-account-service.url", () -> required("ONECARD_RISK_IT_ACCOUNT_URL"));
        properties.add("spring.security.oauth2.client.registration.onecard-account-service.provider", () -> "real-identity");
        properties.add("spring.security.oauth2.client.registration.onecard-account-service.client-id", () -> required("ONECARD_RISK_IT_READ_CLIENT_ID"));
        properties.add("spring.security.oauth2.client.registration.onecard-account-service.client-secret", () -> required("ONECARD_RISK_IT_READ_CLIENT_SECRET"));
        properties.add("spring.security.oauth2.client.registration.onecard-account-service.authorization-grant-type", () -> "client_credentials");
        properties.add("spring.security.oauth2.client.registration.onecard-account-service.scope", () -> "onecard.account.balance.read");
        properties.add("spring.security.oauth2.client.provider.real-identity.token-uri", () -> required("ONECARD_RISK_IT_TOKEN_URL"));
    }

    @Test
    void evaluatesAuthoritativeAccountAndCardStatusUsingRealIdentity() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String fixtureToken = fixtureToken();
        UUID account = UUID.fromString(write(fixtureToken, "POST", "/accounts", "{\"operationId\":\"account-" + suffix
                + "\",\"subjectSource\":\"risk-it\",\"subjectRef\":\"" + suffix + "\",\"currency\":\"CNY\"}")
                .get("accountId").asString());
        UUID card = UUID.fromString(write(fixtureToken, "POST", "/cards", "{\"operationId\":\"card-" + suffix
                + "\",\"issuer\":\"risk-it\",\"cardToken\":\"opaque-test-" + suffix + "\"}").get("cardId").asString());
        UUID otherAccount = UUID.fromString(write(fixtureToken, "POST", "/accounts", "{\"operationId\":\"other-" + suffix
                + "\",\"subjectSource\":\"risk-it\",\"subjectRef\":\"other-" + suffix + "\",\"currency\":\"CNY\"}")
                .get("accountId").asString());
        write(fixtureToken, "PUT", "/accounts/" + account + "/cards/" + card,
                "{\"operationId\":\"bind-" + suffix + "\",\"reason\":\"Integration test\"}");

        riskService.publish(new PublishRiskRulesDTO(new BigDecimal("100.00"), new BigDecimal("100.00"), 10L,
                new BigDecimal("100.00"), new BigDecimal("100.00"), 10L, "integration test"), "integration-test");
        assertThat(statusService.check(account, card)).isEqualTo(AccountCardStatusService.Status.ACTIVE);
        assertThat(riskService.evaluate(request("pass-" + suffix, account, card)).decision()).isEqualTo(RiskDecision.PASS);
        assertThat(riskService.evaluate(request("wrong-owner-" + suffix, otherAccount, card)).decision()).isEqualTo(RiskDecision.REJECT);
        assertThat(statusService.check(account, UUID.randomUUID())).isEqualTo(AccountCardStatusService.Status.UNAVAILABLE);

        write(fixtureToken, "PATCH", "/cards/" + card + "/status", "{\"operationId\":\"freeze-card-" + suffix
                + "\",\"targetStatus\":\"FROZEN\",\"reason\":\"Integration test\"}");
        assertThat(riskService.evaluate(request("frozen-card-" + suffix, account, card)).decision()).isEqualTo(RiskDecision.REJECT);
        write(fixtureToken, "PATCH", "/cards/" + card + "/status", "{\"operationId\":\"unfreeze-card-" + suffix
                + "\",\"targetStatus\":\"ACTIVE\",\"reason\":\"Integration test\"}");
        write(fixtureToken, "PATCH", "/accounts/" + account + "/status", "{\"operationId\":\"freeze-account-" + suffix
                + "\",\"targetStatus\":\"FROZEN\",\"reason\":\"Integration test\"}");
        assertThat(riskService.evaluate(request("frozen-account-" + suffix, account, card)).decision()).isEqualTo(RiskDecision.REJECT);
    }

    private String fixtureToken() throws Exception {
        String form = "grant_type=client_credentials&client_id=" + encode(required("ONECARD_RISK_IT_FIXTURE_CLIENT_ID"))
                + "&client_secret=" + encode(required("ONECARD_RISK_IT_FIXTURE_CLIENT_SECRET"))
                + "&scope=" + encode("onecard.account.card.manage");
        HttpRequest request = HttpRequest.newBuilder(URI.create(required("ONECARD_RISK_IT_TOKEN_URL")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body()).get("access_token").asString();
    }

    private JsonNode write(String token, String method, String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(required("ONECARD_RISK_IT_ACCOUNT_URL")
                        + "/api/account/internal/v1" + path))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isIn(200, 201);
        JsonNode result = json.readTree(response.body());
        assertThat(result.get("code").asString()).isEqualTo("SUCCESS");
        return result.get("data");
    }

    private static EvaluateRiskDTO request(String id, UUID account, UUID card) {
        return new EvaluateRiskDTO(id, account, card, "1.00", RiskTransactionMode.ONLINE,
                Instant.parse("2026-11-19T02:00:00Z"));
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing integration setting: " + name);
        return value;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
