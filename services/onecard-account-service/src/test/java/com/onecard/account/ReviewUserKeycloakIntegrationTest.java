package com.onecard.account;

import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.api.dto.ReservationDecision;
import com.onecard.account.api.dto.SettleReservationDTO;
import com.onecard.account.service.AccountDomainService;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "ONECARD_REVIEW_KEYCLOAK_IT_ENABLED", matches = "true")
class ReviewUserKeycloakIntegrationTest {
    @Autowired private AccountDomainService account;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("onecard.security.issuer-uri", () -> required("ONECARD_REVIEW_IDP_ISSUER"));
        properties.add("onecard.security.audience", () -> "onecard-account-service");
        properties.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> required("ONECARD_REVIEW_IDP_JWKS"));
        properties.add("spring.flyway.enabled", () -> true);
        properties.add("onecard.account.review.enabled", () -> true);
        properties.add("onecard.account.review.allowed-clients", () -> "onecard-review-test");
    }

    @Test
    void realUserTokenAuthorizesAndAuditsTheDecision() throws Exception {
        String admin = token("reviewer", required("ONECARD_REVIEW_ADMIN_PASSWORD"));
        String user = token("reader", required("ONECARD_REVIEW_USER_PASSWORD"));
        var claims = json.readTree(java.util.Base64.getUrlDecoder().decode(admin.split("\\.")[1]));
        assertThat(claims.has("sub")).as("User token must contain a subject").isTrue();
        String subject = claims.get("sub").asString();
        String suffix = UUID.randomUUID().toString();
        var holder = account.createAccount(new CreateAccountDTO("account-" + suffix, "test", suffix, CurrencyCode.CNY), "fixture");
        var card = account.registerCard(new RegisterCardDTO("card-" + suffix, "test", "test-card-token-" + suffix), "fixture");
        account.bindCard(holder.accountId(), card.cardId(), new BindCardDTO("bind-" + suffix, "fixture"), "fixture");
        account.credit(new CreditFundsDTO("credit-" + suffix, holder.accountId(), "5.00", CurrencyCode.CNY,
                "TOP_UP", "source-" + suffix), "fixture");
        var reservation = account.createReservation(new CreateReservationDTO("reserve-" + suffix, holder.accountId(),
                card.cardId(), "test-terminal", "5.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "fixture");
        String hold = "hold-" + suffix;
        account.settleReservation(reservation.reservationId(), new SettleReservationDTO(hold, hold,
                ReservationDecision.NEED_REVIEW, "2.00", "fixture"), "fixture");
        String operation = "review-" + suffix;
        String body = "{\"operationId\":\"" + operation + "\",\"holdOperationId\":\"" + hold
                + "\",\"decision\":\"APPROVE\",\"reason\":\"Verified\"}";
        mvc.perform(post("/api/account/reviews").header("Authorization", "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/account/reviews").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operationId").value(operation));
        assertThat(jdbc.queryForObject("SELECT actor_service FROM account_audit WHERE operation_id = ?",
                String.class, operation)).isEqualTo("user:" + subject);
    }

    private String token(String username, String password) throws Exception {
        String form = "grant_type=password&client_id=onecard-review-test&scope=openid%20onecard.account.review"
                + "&username=" + encode(username) + "&password=" + encode(password);
        var request = HttpRequest.newBuilder(URI.create(required("ONECARD_REVIEW_IDP_TOKEN")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            var error = json.readTree(response.body()).get("error");
            throw new IllegalStateException("Identity token request failed with HTTP " + response.statusCode()
                    + " error=" + (error == null ? "unknown" : error.asString()));
        }
        return json.readTree(response.body()).get("access_token").asString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing integration setting: " + name);
        return value;
    }

}
