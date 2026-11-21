package com.onecard.risk;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"onecard.risk.management.enabled=true",
        "onecard.risk.management.allowed-clients=onecard-review-test"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "ONECARD_REVIEW_KEYCLOAK_IT_ENABLED", matches = "true")
class RiskManagementKeycloakIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("onecard.security.issuer-uri", () -> required("ONECARD_REVIEW_IDP_ISSUER"));
        properties.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> required("ONECARD_REVIEW_IDP_JWKS"));
        if (System.getenv("ONECARD_RISK_MANAGEMENT_TEST_URL") != null) {
            properties.add("spring.datasource.url", () -> required("ONECARD_RISK_MANAGEMENT_TEST_URL"));
            properties.add("spring.datasource.username", () -> required("ONECARD_RISK_MANAGEMENT_TEST_USER"));
            properties.add("spring.datasource.password", () -> required("ONECARD_RISK_MANAGEMENT_TEST_PASSWORD"));
            properties.add("spring.flyway.url", () -> required("ONECARD_RISK_MANAGEMENT_TEST_URL"));
            properties.add("spring.flyway.user", () -> "root@onecard");
            properties.add("spring.flyway.password", () -> "");
            properties.add("spring.flyway.schemas", () -> required("ONECARD_RISK_MANAGEMENT_TEST_SCHEMA"));
            properties.add("spring.flyway.default-schema", () -> required("ONECARD_RISK_MANAGEMENT_TEST_SCHEMA"));
        }
    }

    @Test
    void realAdministratorPublishesAndRollsBackOnceWithPersonalAudit() throws Exception {
        String admin = token("reviewer", required("ONECARD_REVIEW_ADMIN_PASSWORD"));
        String reader = token("reader", required("ONECARD_REVIEW_USER_PASSWORD"));
        String subject = json.readTree(java.util.Base64.getUrlDecoder().decode(admin.split("\\.")[1]))
                .get("sub").asString();
        String command = "user-rules-" + UUID.randomUUID();
        String body = """
                {"accountSingle":10,"accountDaily":100,"accountCount":10,
                 "cardSingle":10,"cardDaily":100,"cardCount":10,"changeReason":"Identity integration"}
                """;
        mvc.perform(post("/api/risk/internal/v2/rules").header("Authorization", "Bearer " + reader)
                .header("Idempotency-Key", command).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        String first = publish(admin, command, body);
        assertThat(publish(admin, command, body)).isEqualTo(first);
        var version = json.readTree(first).get("data");
        assertThat(version.get("actorId").asString()).isEqualTo("user:" + subject);
        long id = version.get("versionId").asLong();
        assertThat(jdbc.queryForObject("SELECT actor_id FROM risk_audit WHERE action = 'RULE_PUBLISHED' AND entity_id = ?",
                String.class, Long.toString(id))).isEqualTo("user:" + subject);
        mvc.perform(post("/api/risk/internal/v2/rules").header("Authorization", "Bearer " + admin)
                .header("Idempotency-Key", command).contentType("application/json").content(body.replace("\"accountSingle\":10", "\"accountSingle\":11")))
                .andExpect(status().isConflict());
        String rollback = command + "-rollback";
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/risk/internal/v2/rules/" + id + "/rollback")
                    .header("Authorization", "Bearer " + admin).header("Idempotency-Key", rollback)
                    .contentType("application/json").content("{\"reason\":\"Restore verified policy\"}"))
                    .andExpect(status().isOk());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_management_command WHERE operation_id IN (?, ?)",
                Integer.class, command, rollback)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_audit WHERE action = 'RULE_PUBLISHED' AND entity_id = ?",
                Integer.class, Long.toString(id))).isEqualTo(1);
    }

    private String publish(String token, String command, String body) throws Exception {
        return mvc.perform(post("/api/risk/internal/v2/rules").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", command).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String token(String username, String password) throws Exception {
        String form = "grant_type=password&client_id=onecard-review-test&scope=openid%20onecard.risk.rules.manage"
                + "&username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(URI.create(required("ONECARD_REVIEW_IDP_TOKEN")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("Identity token HTTP status").isEqualTo(200);
        return json.readTree(response.body()).get("access_token").asString();
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing integration setting: " + name);
        return value;
    }
}
