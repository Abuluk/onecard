package com.onecard.account;

import com.onecard.account.service.AccountDomainService;

import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.ReservationDecision;
import com.onecard.account.api.dto.SettleReservationDTO;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onecard.common.exception.BizException;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.MDC;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.RequestBody;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.hamcrest.Matchers.containsString;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
@Import(AccountServiceSecurityIntegrationTest.ProbeController.class)
class AccountServiceSecurityIntegrationTest {

    private static final String ISSUER = "http://issuer.test/realms/onecard-dev";
    private static final String AUDIENCE = "onecard-account-service";
    private static final String DATABASE_URL = databaseUrl();
    private static final String DATABASE_SCHEMA = System.getenv().getOrDefault("ONECARD_ACCOUNT_LEDGER_IT_SCHEMA",
            "PUBLIC");
    private static final String DATABASE_USERNAME = System.getenv().getOrDefault(
            "ONECARD_ACCOUNT_LEDGER_IT_USERNAME", "sa");
    private static final String DATABASE_PASSWORD = System.getenv().getOrDefault(
            "ONECARD_ACCOUNT_LEDGER_IT_PASSWORD", "");
    private static final String SCOPE = "onecard.account.test";
    private static final String BALANCE_SCOPE = "onecard.account.balance.read";
    private static final String CREDIT_SCOPE = "onecard.account.funds.credit";
    private static final String DEBIT_SCOPE = "onecard.account.funds.debit";
    private static final String RESERVE_SCOPE = "onecard.account.reserve.manage";
    private static final String RECONCILIATION_SCOPE = "onecard.account.reconciliation.read";
    private static final String KEY_ID = "account-service-test-key";
    private static final KeyPair SIGNING_KEY = generateKeyPair();
    private static final KeyPair WRONG_SIGNING_KEY = generateKeyPair();
    private static final JwksServer JWKS_SERVER = new JwksServer(SIGNING_KEY);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountDomainService accountService;

    @Autowired
    private JdbcTemplate jdbc;

    @LocalServerPort
    private int serverPort;

    @DynamicPropertySource
    static void securityProperties(DynamicPropertyRegistry registry) {
        registry.add("onecard.security.issuer-uri", () -> ISSUER);
        registry.add("onecard.security.audience", () -> AUDIENCE);
        registry.add("onecard.account.review.enabled", () -> true);
        registry.add("onecard.account.review.allowed-clients", () -> "review-console");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", JWKS_SERVER::uri);
        registry.add("spring.datasource.url", () -> DATABASE_URL);
        registry.add("spring.datasource.username", () -> DATABASE_USERNAME);
        registry.add("spring.datasource.password", () -> DATABASE_PASSWORD);
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        if (System.getenv("ONECARD_ACCOUNT_LEDGER_IT_MIGRATION_URL") != null) {
            registry.add("spring.flyway.url", () -> System.getenv("ONECARD_ACCOUNT_LEDGER_IT_MIGRATION_URL"));
            registry.add("spring.flyway.user", () -> System.getenv("ONECARD_ACCOUNT_LEDGER_IT_MIGRATION_USERNAME"));
            registry.add("spring.flyway.password", () -> System.getenv("ONECARD_ACCOUNT_LEDGER_IT_MIGRATION_PASSWORD"));
        }
        registry.add("spring.flyway.table", () -> System.getenv().getOrDefault(
                "ONECARD_ACCOUNT_LEDGER_IT_FLYWAY_TABLE", "flyway_account_http_it"));
        registry.add("spring.flyway.schemas", () -> DATABASE_SCHEMA);
        registry.add("spring.flyway.default-schema", () -> DATABASE_SCHEMA);
        registry.add("spring.flyway.create-schemas", () -> false);
    }

    @AfterAll
    static void stopJwksServer() {
        JWKS_SERVER.close();
    }

    @Test
    void requiresServiceIdentityForInternalApi() throws Exception {
        mockMvc.perform(get("/test/service-auth"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"));
    }

    @Test
    void selfServiceRequestsAreScopedToTheAuthenticatedAccountAndIdempotent() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO("self-service-account-" + suffix,
                "test-directory", suffix, CurrencyCode.CNY), "fixture");
        String user = "Bearer " + portalRoleToken(account.accountId().toString(), "onecard-user");
        String operationId = UUID.randomUUID().toString();
        String date = java.time.LocalDate.now().plusDays(1).toString();
        String body = "{\"operationId\":\"" + operationId
                + "\",\"requestType\":\"CARD_PICKUP\",\"detail\":\"学生卡 · 校园卡预约领卡\","
                + "\"pickupLocation\":\"东区一卡通服务中心\",\"pickupDate\":\"" + date + "\"}";
        String path = "/api/account/v1/me/service-requests";

        mockMvc.perform(post(path).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.requestType").value("CARD_PICKUP"))
                .andExpect(jsonPath("$.data.status").value("RECEIVED"));
        mockMvc.perform(post(path).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mockMvc.perform(get(path).header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(get(path).header("Authorization", "Bearer " + portalRoleToken(
                        account.accountId().toString(), "onecard-admin")))
                .andExpect(status().isForbidden());

        String conflict = body.replace("校园卡预约领卡", "不同预约");
        mockMvc.perform(post(path).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(conflict))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_self_service_request WHERE account_id = ?",
                Integer.class, account.accountId().toString())).isEqualTo(1);
    }

    @Test
    void cardholdersCanListAndIdempotentlyToggleOnlyTheirOwnCardLossStatus() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO("self-card-account-" + suffix,
                "test-directory", suffix, CurrencyCode.CNY), "fixture");
        var card = accountService.registerCard(new RegisterCardDTO("self-card-register-" + suffix,
                "test-issuer", "opaque-self-card-" + suffix), "fixture");
        accountService.bindCard(account.accountId(), card.cardId(), new BindCardDTO("self-card-bind-" + suffix,
                "fixture"), "fixture");

        String user = "Bearer " + portalRoleToken(account.accountId().toString(), "onecard-user");
        String cardsPath = "/api/account/v1/me/cards";
        mockMvc.perform(get(cardsPath).header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].cardId").value(card.cardId().toString()))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("tokenHash"))));
        mockMvc.perform(get(cardsPath).header("Authorization", "Bearer "
                        + portalRoleToken(account.accountId().toString(), "onecard-admin")))
                .andExpect(status().isForbidden());

        String lostOperationId = UUID.randomUUID().toString();
        String lostBody = "{\"operationId\":\"" + lostOperationId
                + "\",\"targetStatus\":\"LOST\",\"reason\":\"测试挂失\"}";
        String statusPath = cardsPath + "/" + card.cardId() + "/status";
        mockMvc.perform(patch(statusPath).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(lostBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOST"));
        mockMvc.perform(patch(statusPath).header("Authorization", "Bearer "
                        + portalRoleToken(account.accountId().toString(), "onecard-admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(lostBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch(statusPath).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(lostBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOST"));
        mockMvc.perform(get(cardsPath).header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("LOST"));

        String activeBody = "{\"operationId\":\"" + UUID.randomUUID()
                + "\",\"targetStatus\":\"ACTIVE\",\"reason\":\"测试解挂\"}";
        mockMvc.perform(patch(statusPath).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(activeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
        var otherAccount = accountService.createAccount(new CreateAccountDTO("self-card-other-account-" + suffix,
                "test-directory", "other-" + suffix, CurrencyCode.CNY), "fixture");
        mockMvc.perform(get(cardsPath).header("Authorization", "Bearer "
                        + portalRoleToken(otherAccount.accountId().toString(), "onecard-user")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT status FROM card_record WHERE card_id = ?", String.class,
                card.cardId().toString())).isEqualTo("ACTIVE");
    }

    @Test
    void subsidyBatchRequiresTwoAdministratorsAndCreditsEachAccountIdempotently() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String source = "student-" + suffix;
        var firstAccount = accountService.createAccount(new CreateAccountDTO("subsidy-account-a-" + suffix,
                source, "student-a-" + suffix, CurrencyCode.CNY), "fixture");
        var secondAccount = accountService.createAccount(new CreateAccountDTO("subsidy-account-b-" + suffix,
                source, "student-b-" + suffix, CurrencyCode.CNY), "fixture");
        String adminA = "Bearer " + portalRoleToken("subsidy-admin-a-" + suffix, "onecard-admin");
        String adminB = "Bearer " + portalRoleToken("subsidy-admin-b-" + suffix, "onecard-admin");
        String user = "Bearer " + portalRoleToken("subsidy-user-" + suffix, "onecard-user");
        String operationId = UUID.randomUUID().toString();
        String createBody = "{\"operationId\":\"" + operationId
                + "\",\"name\":\"冬季生活补助\",\"department\":\"学生工作处\","
                + "\"scopeType\":\"SUBJECT_SOURCE\",\"subjectSource\":\"" + source + "\",\"accountIds\":[],"
                + "\"amountPerRecipient\":\"200.00\",\"reason\":\"困难学生补助\"}";
        String basePath = "/api/account/v1/admin/subsidies";

        mockMvc.perform(get(basePath + "/scopes").header("Authorization", user))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(basePath).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(basePath).header("Authorization", adminA)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.data.recipientCount").value(2))
                .andExpect(jsonPath("$.data.totalAmount").value("400.00"));

        UUID batchId = jdbc.queryForObject("SELECT batch_id FROM subsidy_batch WHERE operation_id = ?",
                (rs, row) -> UUID.fromString(rs.getString("batch_id")), operationId);
        String approvalOne = "{\"operationId\":\"" + UUID.randomUUID()
                + "\",\"decision\":\"APPROVE\",\"comment\":\"名单核验完成\"}";
        mockMvc.perform(post(basePath + "/" + batchId + "/approvals").header("Authorization", adminA)
                        .contentType(MediaType.APPLICATION_JSON).content(approvalOne))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.data.approvedCount").value(1));

        String approvalTwo = "{\"operationId\":\"" + UUID.randomUUID()
                + "\",\"decision\":\"APPROVE\",\"comment\":\"预算复核通过\"}";
        mockMvc.perform(post(basePath + "/" + batchId + "/approvals").header("Authorization", adminB)
                        .contentType(MediaType.APPLICATION_JSON).content(approvalTwo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedCount").value(2));

        String disbursement = basePath + "/" + batchId + "/recipients/" + firstAccount.accountId() + "/disbursements";
        mockMvc.perform(post(disbursement).header("Authorization", adminA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ISSUED"))
                .andExpect(jsonPath("$.data.journalId").isNotEmpty());
        mockMvc.perform(post(disbursement).header("Authorization", adminA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ISSUED"));

        assertThat(accountService.getBalance(firstAccount.accountId()).availableBalance()).isEqualTo("200.00");
        assertThat(accountService.getBalance(secondAccount.accountId()).availableBalance()).isEqualTo("0.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id LIKE ?",
                Integer.class, "subsidy:" + batchId + ":%" )).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_audit WHERE entity_type = 'SUBSIDY_BATCH' "
                + "AND entity_id = ?", Integer.class, batchId.toString())).isEqualTo(4);
    }

    @Test
    void reviewRequiresAnAuthorizedPersonAndRecordsTheirSubject() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO("review-account-" + suffix,
                "test-directory", suffix, CurrencyCode.CNY), "fixture");
        var card = accountService.registerCard(new RegisterCardDTO("review-card-" + suffix,
                "test", "opaque-card-" + suffix), "fixture");
        accountService.bindCard(account.accountId(), card.cardId(), new BindCardDTO("review-bind-" + suffix, "fixture"), "fixture");
        accountService.credit(new CreditFundsDTO("review-credit-" + suffix, account.accountId(), "5.00",
                CurrencyCode.CNY, "TOP_UP", "review-source-" + suffix), "fixture");
        var reservation = accountService.createReservation(new CreateReservationDTO("review-reserve-" + suffix,
                account.accountId(), card.cardId(), "test-terminal", "5.00", CurrencyCode.CNY, 1L,
                Instant.now().plusSeconds(3600)), "fixture");
        String hold = "review-hold-" + suffix;
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO(hold, hold,
                ReservationDecision.NEED_REVIEW, "2.00", "fixture"), "fixture");
        String operation = "review-decision-" + suffix;
        String body = "{\"operationId\":\"" + operation + "\",\"holdOperationId\":\"" + hold
                + "\",\"decision\":\"APPROVE\",\"reason\":\"Verified\"}";
        mockMvc.perform(post("/api/account/reviews").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/account/reviews").header("Authorization", "Bearer " + token(SIGNING_KEY,
                        ISSUER, AUDIENCE, "onecard.account.review", "review-console", Instant.now().plusSeconds(60)))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        String authorization = "Bearer " + reviewUserToken("reviewer-" + suffix);
        mockMvc.perform(post("/api/account/reviews").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.operationId").value(operation));
        mockMvc.perform(post("/api/account/reviews").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.operationId").value(operation));
        assertThat(jdbc.queryForObject("SELECT actor_service FROM account_audit WHERE operation_id = ?",
                String.class, operation)).isEqualTo("user:reviewer-" + suffix);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, operation)).isEqualTo(1);
        mvcCompensationPermissions();
    }

    private void mvcCompensationPermissions() throws Exception {
        mockMvc.perform(post("/api/account/reviews/compensations").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/account/reviews/compensations")
                        .header("Authorization", "Bearer " + reviewUserToken("reviewer"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/account/reviews/compensations")
                        .header("Authorization", "Bearer " + reviewUserToken("reviewer", "onecard.account.compensate"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void debitCommandsRequireTheDebitScopeAndApprovedClient() throws Exception {
        String path = "/api/account/internal/v1/funds/debit-commands/example";
        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                        BALANCE_SCOPE, "onecard-transaction-to-account", Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                        DEBIT_SCOPE, "onecard-risk-to-account", Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                        DEBIT_SCOPE, "onecard-transaction-to-account", Instant.now().plusSeconds(60))))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/account/internal/v1/funds/debit-commands")
                        .header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                                DEBIT_SCOPE, "onecard-transaction-to-account", Instant.now().plusSeconds(60)))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void debitCommandHttpRetryReturnsTheOriginalRejection() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO("command-http-account-" + suffix,
                "test-directory", "subject-" + suffix, CurrencyCode.CNY), "card-admin");
        var card = accountService.registerCard(new RegisterCardDTO("command-http-card-" + suffix,
                "test-issuer", "opaque-token-" + suffix), "card-admin");
        accountService.bindCard(account.accountId(), card.cardId(),
                new BindCardDTO("command-http-bind-" + suffix, "HTTP test"), "card-admin");
        String operation = "command-http-" + suffix;
        String body = "{\"operationId\":\"" + operation + "\",\"accountId\":\"" + account.accountId()
                + "\",\"cardId\":\"" + card.cardId() + "\",\"amount\":\"5.00\",\"currency\":\"CNY\","
                + "\"sourceType\":\"SALE\",\"sourceRef\":\"" + operation + "\"}";
        String authorization = "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE, DEBIT_SCOPE,
                "onecard-transaction-to-account", Instant.now().plusSeconds(60));
        mockMvc.perform(post("/api/account/internal/v1/funds/debit-commands").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.reason").value("INSUFFICIENT_FUNDS"));
        accountService.credit(new CreditFundsDTO("command-http-credit-" + suffix, account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "command-http-credit-" + suffix), "payment-adapter");
        mockMvc.perform(post("/api/account/internal/v1/funds/debit-commands").header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.reason").value("INSUFFICIENT_FUNDS"));
        mockMvc.perform(get("/api/account/internal/v1/funds/debit-commands/" + operation)
                        .header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"));
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("10.00");
    }

    @Test
    void acceptsOnlySignedTokensWithTheAccountAudienceAndScope() throws Exception {
        requestWithToken(token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60)))
                .andExpect(status().isOk());
        requestWithToken(token(SIGNING_KEY, ISSUER, AUDIENCE, "onecard.risk.invoke", Instant.now().plusSeconds(60)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.message").value("Access is denied"));
        requestWithToken(token(SIGNING_KEY, ISSUER, "onecard-risk-service", SCOPE, Instant.now().plusSeconds(60)))
                .andExpect(status().isUnauthorized());
        requestWithToken(token(SIGNING_KEY, "https://wrong-issuer.test", AUDIENCE, SCOPE,
                        Instant.now().plusSeconds(60)))
                .andExpect(status().isUnauthorized());
        requestWithToken(token(WRONG_SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60)))
                .andExpect(status().isUnauthorized());
        requestWithToken(token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().minusSeconds(60)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesOperationScopesAndDeniesUnknownAccountRoutes() throws Exception {
        mockMvc.perform(get("/api/account/internal/v1/accounts/550e8400-e29b-41d4-a716-446655440000/balance")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, BALANCE_SCOPE, Instant.now().plusSeconds(60))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(post("/api/account/internal/v1/funds/credits")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, CREDIT_SCOPE, "onecard-payment-adapter-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/api/account/internal/v1/funds/credits")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, CREDIT_SCOPE, "onecard-clearing-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(post("/api/account/internal/v1/funds/reversals")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, "onecard.account.funds.reverse",
                                "onecard-clearing-to-account", Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(post("/api/account/internal/v1/reservations")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, RESERVE_SCOPE, "onecard-device-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/api/account/internal/v1/reservations")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, DEBIT_SCOPE, "onecard-transaction-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/account/internal/v1/reservations/8dcf0f0a-34e1-4ed0-8ab0-44d7483f1a8b")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, RESERVE_SCOPE, "onecard-device-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/account/internal/v1/reservations/8dcf0f0a-34e1-4ed0-8ab0-44d7483f1a8b")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, RESERVE_SCOPE, "onecard-risk-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/account/internal/v1/funds/credits")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, CREDIT_SCOPE, Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/account/internal/v1/funds/credits")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, DEBIT_SCOPE, Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        mockMvc.perform(get("/api/account/internal/v1/unknown")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, BALANCE_SCOPE, Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/account/internal/v1/accounts/550e8400-e29b-41d4-a716-446655440000/balance")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, BALANCE_SCOPE, "onecard-device-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/account/internal/v1/accounts/550e8400-e29b-41d4-a716-446655440000/balance"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/account/internal/v1/accounts/550e8400-e29b-41d4-a716-446655440000/balance")
                        .header("Authorization", "Bearer " + token(
                                SIGNING_KEY, ISSUER, AUDIENCE, "onecard.account.invoke", Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());
    }

    @Test
    void postedSpendingRequiresTheTransactionCallerAndValidatesWindowDays() throws Exception {
        String path = "/api/account/internal/v1/accounts/550e8400-e29b-41d4-a716-446655440000/posted-spending";
        String before = Instant.now().toString();
        Instant expires = Instant.now().plusSeconds(60);
        String allowed = "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE, BALANCE_SCOPE, expires);
        String denied = "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE, BALANCE_SCOPE, "onecard-risk-to-account", expires);
        mockMvc.perform(get(path).param("before", before).param("days", "7", "30").header("Authorization", allowed))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.amountsByDays['7']").value(0))
                .andExpect(jsonPath("$.data.amountsByDays['30']").value(0));
        mockMvc.perform(get(path).param("before", before).param("days", "366").header("Authorization", allowed))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(path).param("before", before).param("days", "7").header("Authorization", denied))
                .andExpect(status().isForbidden());
    }

    @Test
    void journalSnapshotsRequireTheDedicatedScopeAndClearingCaller() throws Exception {
        String path = "/api/account/internal/v1/reconciliation/journals";
        String from = Instant.now().minusSeconds(60).toString();
        String to = Instant.now().toString();

        mockMvc.perform(get(path).param("from", from).param("to", to).param("limit", "100"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(path).param("from", from).param("to", to).param("limit", "100")
                        .header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                                BALANCE_SCOPE, "onecard-clearing-to-account", Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).param("from", from).param("to", to).param("limit", "100")
                        .header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                                RECONCILIATION_SCOPE, "onecard-payment-adapter-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).param("from", from).param("to", to).param("limit", "100")
                        .header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                                RECONCILIATION_SCOPE, "onecard-clearing-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.items").isArray());
        mockMvc.perform(get(path).param("from", from).param("to", to).param("limit", "501")
                        .header("Authorization", "Bearer " + token(SIGNING_KEY, ISSUER, AUDIENCE,
                                RECONCILIATION_SCOPE, "onecard-clearing-to-account",
                                Instant.now().plusSeconds(60))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void runtimeApiDocsDescribeJournalSnapshotParametersAndAuthentication() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/api/account/internal/v1/reconciliation/journals")))
                .andExpect(content().string(containsString("afterCreatedAt")))
                .andExpect(content().string(containsString("afterJournalId")))
                .andExpect(content().string(containsString("serviceBearer")))
                .andExpect(content().string(containsString(RECONCILIATION_SCOPE)))
                .andExpect(jsonPath("$.paths['/api/account/v1/me/service-requests'].get.security[0].bearerAuth")
                        .isArray())
                .andExpect(jsonPath("$.paths['/api/account/v1/me/service-requests'].post.requestBody").exists())
                .andExpect(jsonPath("$.paths['/api/account/v1/me/cards'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/account/v1/me/cards/{cardId}/status'].patch.requestBody")
                        .exists());
    }

    @Test
    void retriesOnceWhenTheHttpResponseIsLostAfterTheDebitCommits() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String debitOperationId = "http-lost-debit-" + suffix;
        var account = accountService.createAccount(new CreateAccountDTO(
                "http-lost-account-" + suffix, "test-directory", "subject-" + suffix, CurrencyCode.CNY),
                "card-admin");
        var card = accountService.registerCard(new RegisterCardDTO(
                "http-lost-card-" + suffix, "test-issuer", "opaque-token-" + suffix), "card-admin");
        accountService.bindCard(account.accountId(), card.cardId(),
                new BindCardDTO("http-lost-bind-" + suffix, "HTTP response-loss test"), "card-admin");
        accountService.credit(new CreditFundsDTO("http-lost-credit-" + suffix, account.accountId(), "10.00",
                CurrencyCode.CNY, "TEST_TOP_UP", "source-" + suffix), "payment-adapter");

        String requestBody = "{\"operationId\":\"" + debitOperationId + "\",\"accountId\":\""
                + account.accountId() + "\",\"cardId\":\"" + card.cardId()
                + "\",\"amount\":\"2.00\",\"currency\":\"CNY\","
                + "\"sourceType\":\"HTTP_TEST\",\"sourceRef\":\"source-" + suffix + "\"}";
        byte[] requestBytes = requestBody.getBytes(StandardCharsets.UTF_8);
        String bearerToken = token(SIGNING_KEY, ISSUER, AUDIENCE, DEBIT_SCOPE,
                "onecard-transaction-to-account", Instant.now().plusSeconds(60));
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest backendRetry = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort
                        + "/api/account/internal/v1/funds/debits"))
                .header("Authorization", "Bearer " + bearerToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(requestBytes))
                .build();
        AtomicInteger committedResponseStatus = new AtomicInteger(-1);
        CountDownLatch upstreamCompleted = new CountDownLatch(1);

        try (ServerSocket responseDroppingProxy = new ServerSocket()) {
            responseDroppingProxy.bind(new InetSocketAddress("127.0.0.1", 0));
            var executor = Executors.newSingleThreadExecutor();
            try {
                var upstream = executor.submit(() -> {
                    try (Socket downstream = responseDroppingProxy.accept()) {
                        downstream.setSoLinger(true, 0);
                        readRequestBody(downstream);
                        HttpResponse<byte[]> committed = client.send(backendRetry,
                                HttpResponse.BodyHandlers.ofByteArray());
                        committedResponseStatus.set(committed.statusCode());
                    } catch (IOException | InterruptedException exception) {
                        throw new IllegalStateException("Response-loss proxy failed", exception);
                    } finally {
                        upstreamCompleted.countDown();
                    }
                });

                HttpRequest initialRequest = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                                + responseDroppingProxy.getLocalPort() + "/api/account/internal/v1/funds/debits"))
                        .header("Authorization", "Bearer " + bearerToken)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(requestBytes))
                        .build();
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> client.send(initialRequest,
                                HttpResponse.BodyHandlers.ofByteArray()))
                        .isInstanceOf(IOException.class);

                assertThat(upstreamCompleted.await(5, TimeUnit.SECONDS)).isTrue();
                upstream.get(5, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }

        assertThat(committedResponseStatus).hasValue(200);
        HttpResponse<String> retry = client.send(backendRetry, HttpResponse.BodyHandlers.ofString());
        assertThat(retry.statusCode()).isEqualTo(200);
        assertThat(retry.body()).contains("\"code\":\"SUCCESS\"").contains(debitOperationId);
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("8.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_operation WHERE operation_id = ?",
                Integer.class, debitOperationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, debitOperationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal_line WHERE journal_id = "
                        + "(SELECT journal_id FROM account_journal WHERE operation_id = ?)",
                Integer.class, debitOperationId)).isEqualTo(2);
    }

    @Test
    void lostRejectedCommandResponseCannotTurnIntoDebitAfterTopUp() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String operation = "command-lost-" + suffix;
        var account = accountService.createAccount(new CreateAccountDTO("command-lost-account-" + suffix,
                "test-directory", "subject-" + suffix, CurrencyCode.CNY), "card-admin");
        var card = accountService.registerCard(new RegisterCardDTO("command-lost-card-" + suffix,
                "test-issuer", "opaque-token-" + suffix), "card-admin");
        accountService.bindCard(account.accountId(), card.cardId(),
                new BindCardDTO("command-lost-bind-" + suffix, "Response-loss test"), "card-admin");
        String body = "{\"operationId\":\"" + operation + "\",\"accountId\":\"" + account.accountId()
                + "\",\"cardId\":\"" + card.cardId() + "\",\"amount\":\"5.00\",\"currency\":\"CNY\","
                + "\"sourceType\":\"SALE\",\"sourceRef\":\"" + operation + "\"}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String bearer = token(SIGNING_KEY, ISSUER, AUDIENCE, DEBIT_SCOPE, "onecard-transaction-to-account",
                Instant.now().plusSeconds(60));
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest backend = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort
                        + "/api/account/internal/v1/funds/debit-commands"))
                .header("Authorization", "Bearer " + bearer).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
        try (ServerSocket proxy = new ServerSocket()) {
            proxy.bind(new InetSocketAddress("127.0.0.1", 0));
            try (var executor = Executors.newSingleThreadExecutor()) {
                var upstream = executor.submit(() -> {
                    try (Socket downstream = proxy.accept()) {
                        downstream.setSoLinger(true, 0);
                        readRequestBody(downstream);
                        return client.send(backend, HttpResponse.BodyHandlers.ofString());
                    }
                });
                HttpRequest first = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + proxy.getLocalPort()
                                + "/api/account/internal/v1/funds/debit-commands"))
                        .header("Authorization", "Bearer " + bearer).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> client.send(first, HttpResponse.BodyHandlers.ofString()))
                        .isInstanceOf(IOException.class);
                HttpResponse<String> discarded = upstream.get(10, TimeUnit.SECONDS);
                assertThat(discarded.statusCode()).isEqualTo(200);
                assertThat(discarded.body()).contains("\"status\":\"REJECTED\"");
            }
        }
        accountService.credit(new CreditFundsDTO("command-lost-credit-" + suffix, account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "command-lost-credit-" + suffix), "payment-adapter");
        HttpResponse<String> retried = client.send(backend, HttpResponse.BodyHandlers.ofString());
        assertThat(retried.statusCode()).isEqualTo(200);
        assertThat(retried.body()).contains("\"status\":\"REJECTED\"").contains("INSUFFICIENT_FUNDS");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("10.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, operation)).isZero();
    }

    @Test
    void leavesHealthPublicButProtectsOtherManagementEndpoints() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/env").header("Authorization", "Bearer "
                        + token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/internal/dev/config-probe")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/dev/service-auth-probe")).andExpect(status().isUnauthorized());
    }

    @Test
    void accountManagementCapabilitiesRequireAdministratorRole() throws Exception {
        String admin = reviewUserToken("admin-user");
        String user = portalRoleToken("cardholder", "onecard-user");
        mockMvc.perform(get("/api/account/v1/admin/identity-provisioning")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountProvisioningEnabled").value(false));
        mockMvc.perform(get("/api/account/v1/admin/identity-provisioning")
                        .header("Authorization", "Bearer " + user))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorCanReadOnlyTheCardDetailsNeededByTheDeviceSimulator() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO("simulator-account-" + suffix,
                "test-directory", suffix, CurrencyCode.CNY), "fixture");
        var card = accountService.registerCard(new RegisterCardDTO("simulator-card-" + suffix,
                "test-issuer", "opaque-card-" + suffix), "fixture");
        accountService.bindCard(account.accountId(), card.cardId(), new BindCardDTO("simulator-bind-" + suffix,
                "fixture"), "fixture");

        mockMvc.perform(get("/api/account/v1/admin/accounts/" + account.accountId() + "/cards")
                        .header("Authorization", "Bearer " + reviewUserToken("simulator-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].cardId").value(card.cardId().toString()))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"));
        mockMvc.perform(get("/api/account/v1/admin/accounts/" + account.accountId() + "/cards")
                        .header("Authorization", "Bearer " + portalRoleToken("cardholder", "onecard-user")))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorCanIssueAndBindACardForTheDeviceSimulator() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO("simulator-issue-card-" + suffix,
                "test-directory", suffix, CurrencyCode.CNY), "fixture");
        String path = "/api/account/v1/admin/accounts/" + account.accountId() + "/cards";
        String body = "{\"operationId\":\"simulator-card-" + suffix + "\","
                + "\"issuer\":\"local-simulator\",\"opaqueToken\":\"opaque-local-card-" + suffix + "\"}";
        mockMvc.perform(post(path).header("Authorization", "Bearer "
                        + portalRoleToken("cardholder", "onecard-user"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(path).header("Authorization", "Bearer " + reviewUserToken("simulator-card-admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.cardId").isNotEmpty());
        mockMvc.perform(get("/api/account/v1/admin/accounts/" + account.accountId() + "/cards")
                        .header("Authorization", "Bearer " + reviewUserToken("simulator-card-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        assertThat(mockMvc.perform(get("/api/account/internal/v1/cards/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + portalRoleToken("cardholder", "onecard-user")))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void administratorCanCreateAndReleaseAnIdempotentTerminalReservation() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO("simulator-reservation-" + suffix,
                "test-directory", suffix, CurrencyCode.CNY), "fixture");
        var card = accountService.registerCard(new RegisterCardDTO("simulator-reservation-card-" + suffix,
                "test-issuer", "opaque-reservation-card-" + suffix), "fixture");
        accountService.bindCard(account.accountId(), card.cardId(), new BindCardDTO("simulator-reservation-bind-" + suffix,
                "fixture"), "fixture");
        accountService.credit(new CreditFundsDTO("simulator-reservation-credit-" + suffix, account.accountId(),
                "10.00", CurrencyCode.CNY, "TOP_UP", "simulator-reservation-source-" + suffix), "fixture");

        String operationId = "simulator-reserve-" + suffix;
        String createPath = "/api/account/v1/admin/accounts/" + account.accountId() + "/reservations";
        String createBody = "{\"operationId\":\"" + operationId + "\",\"cardId\":\"" + card.cardId()
                + "\",\"terminalId\":\"sim-reader-01\",\"amount\":\"5.00\","
                + "\"expiresAt\":\"" + Instant.now().plusSeconds(3600) + "\",\"tokenVersion\":1}";
        mockMvc.perform(post(createPath).header("Authorization", "Bearer "
                        + portalRoleToken("cardholder", "onecard-user"))
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isForbidden());

        String admin = "Bearer " + reviewUserToken("simulator-admin-" + suffix);
        var created = mockMvc.perform(post(createPath).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.remainingAmount").value("5.00"))
                .andReturn();
        String body = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(created.getResponse().getContentAsString()).path("data").path("reservationId").asText();
        UUID reservationId = UUID.fromString(body);
        assertThat(new java.math.BigDecimal(accountService.getBalance(account.accountId()).availableBalance()))
                .isEqualByComparingTo("5.00");
        assertThat(new java.math.BigDecimal(accountService.getBalance(account.accountId()).reservedBalance()))
                .isEqualByComparingTo("5.00");

        String releasePath = "/api/account/v1/admin/reservations/" + reservationId + "/releases";
        String releaseBody = "{\"operationId\":\"simulator-release-" + suffix
                + "\",\"amount\":\"5.00\",\"reason\":\"Local simulator cleanup\"}";
        mockMvc.perform(post(releasePath).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(releaseBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RELEASED"));
        assertThat(new java.math.BigDecimal(accountService.getBalance(account.accountId()).availableBalance()))
                .isEqualByComparingTo("10.00");
        assertThat(new java.math.BigDecimal(accountService.getBalance(account.accountId()).reservedBalance()))
                .isEqualByComparingTo("0.00");
    }

    @Test
    void generatedApiDocumentationDescribesTheAccountCardLookup() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/account/v1/admin/accounts/{accountId}/cards'].get.summary")
                        .value("查询账户关联卡片"));
    }

    @Test
    void generatedApiDocumentationDescribesAdminReservationManagement() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/account/v1/admin/accounts/{accountId}/reservations'].post.summary")
                        .value("为终端创建资金预留"))
                .andExpect(jsonPath("$.paths['/api/account/v1/admin/reservations/{reservationId}/releases'].post.summary")
                        .value("释放终端资金预留"))
                .andExpect(jsonPath("$.paths['/api/account/v1/admin/subsidies'].get.security[0].bearerAuth")
                        .isArray())
                .andExpect(jsonPath("$.paths['/api/account/v1/admin/subsidies'].post.requestBody")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/account/v1/admin/subsidies/{batchId}/approvals'].post.requestBody")
                        .exists())
                .andExpect(jsonPath("$.paths['/api/account/v1/admin/subsidies/{batchId}/recipients/{accountId}/disbursements'].post")
                        .exists());
    }

    @Test
    void exposesOnlyApprovedLowCardinalityPlatformMetrics() throws Exception {
        jdbc.queryForObject("SELECT 1", Integer.class);
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        String body = mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body)
                .contains("http_server_requests_seconds_count", "hikaricp_connections_active",
                        "hikaricp_connections_pending", "hikaricp_connections_timeout_total",
                        "hikaricp_connections_acquire_seconds_count", "hikaricp_connections_usage_seconds_count")
                .doesNotContain("disk_free_bytes", "disk_total_bytes", "traceparent", "Authorization");
    }

    @Test
    void recordsW3cTraceIdInMdc() throws Exception {
        String traceId = "0123456789abcdef0123456789abcdef";
        String parentId = "0123456789abcdef";
        String traceparent = "00-" + traceId + "-" + parentId + "-01";

        var result = mockMvc.perform(get("/test/trace-context")
                        .header("Authorization", "Bearer "
                                + token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60)))
                        .header("traceparent", traceparent))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).isEqualTo(traceId);
        String[] responseTraceparent = result.getResponse().getHeader("traceparent").split("-");
        assertThat(responseTraceparent).hasSize(4);
        assertThat(responseTraceparent[0]).isEqualTo("00");
        assertThat(responseTraceparent[1]).isEqualTo(traceId);
        assertThat(responseTraceparent[2]).isNotEqualTo(parentId);
        assertThat(responseTraceparent[3]).matches("[0-9a-f]{2}");
    }

    @Test
    void rejectedServiceRequestReturnsAndAuditsTrustedTraceId(CapturedOutput output) throws Exception {
        String traceId = "0123456789abcdef0123456789abcdef";
        String traceparent = "00-" + traceId + "-0123456789abcdef-01";

        var result = mockMvc.perform(get("/test/service-auth").header("traceparent", traceparent))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andReturn();

        assertThat(result.getResponse().getHeader("traceparent").split("-")[1]).isEqualTo(traceId);
        assertThat(output.getOut()).contains("security_event event=authentication_failed "
                + "service=onecard-account-service method=GET");
        assertThat(output.getOut()).contains(traceId);
    }

    @Test
    void replacesMalformedW3cTraceparent() throws Exception {
        var result = mockMvc.perform(get("/test/trace-context")
                        .header("Authorization", "Bearer "
                                + token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60)))
                        .header("traceparent", "malformed"))
                .andExpect(status().isOk())
                .andReturn();

        String traceId = result.getResponse().getContentAsString();
        assertThat(traceId).matches("[0-9a-f]{32}").isNotEqualTo("malformed");
        assertThat(result.getResponse().getHeader("traceparent"))
                .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}")
                .startsWith("00-" + traceId + "-");
    }

    @Test
    void returnsSharedBusinessErrorContract() throws Exception {
        mockMvc.perform(get("/test/business-error").header("Authorization", "Bearer "
                        + token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DEMO_CONFLICT"))
                .andExpect(jsonPath("$.message").value("Demo request could not be completed"));
    }

    @Test
    void returnsSharedValidationErrorWithoutRejectedValue() throws Exception {
        mockMvc.perform(post("/test/validation")
                        .header("Authorization", "Bearer "
                                + token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"sensitive-account-value\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Request validation failed"));
    }

    @Test
    void hidesUnexpectedExceptionDetailsFromResponse() throws Exception {
        mockMvc.perform(get("/test/unexpected-error").header("Authorization", "Bearer "
                        + token(SIGNING_KEY, ISSUER, AUDIENCE, SCOPE, Instant.now().plusSeconds(60))))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    @Test
    void onlyTheHolderCanCloseAnEligibleAccountAndRetryTheSameOperation() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO(
                "close-holder-" + suffix, "LOCAL_TEST", "close-holder-" + suffix, CurrencyCode.CNY), "test");
        var other = accountService.createAccount(new CreateAccountDTO(
                "other-holder-" + suffix, "LOCAL_TEST", "other-holder-" + suffix, CurrencyCode.CNY), "test");
        String admin = "Bearer " + portalRoleToken(account.accountId().toString(), "onecard-admin");
        String user = "Bearer " + portalRoleToken(account.accountId().toString(), "onecard-user");
        String request = """
                {"operationId":"%s","reason":"Self-service test"}
                """.formatted(UUID.randomUUID());
        mockMvc.perform(post("/api/account/v1/me/closure").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/account/v1/me/closure").header("Authorization", user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post("/api/account/v1/me/closure").header("Authorization", user)
                            .contentType(MediaType.APPLICATION_JSON).content(request))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CLOSED"));
        }
        assertThat(accountService.getAccount(other.accountId()).status().name()).isEqualTo("ACTIVE");
    }

    @Test
    void verifiesAnAppointmentBeforeIssuingExactlyOneCard() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var account = accountService.createAccount(new CreateAccountDTO(
                "pickup-account-" + suffix, "LOCAL_TEST", "pickup-account-" + suffix, CurrencyCode.CNY), "test");
        String user = "Bearer " + portalRoleToken(account.accountId().toString(), "onecard-user");
        String admin = "Bearer " + portalRoleToken("counter-admin", "onecard-admin");
        String appointment = """
                {"operationId":"%s","requestType":"CARD_PICKUP","detail":"Student card", "pickupLocation":"Counter",
                "pickupDate":"%s"}
                """.formatted(UUID.randomUUID(), java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")));
        String body = mockMvc.perform(post("/api/account/v1/me/service-requests").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(appointment))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String requestId = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(body).path("data").path("requestId").asText();
        String actionPath = "/api/account/v1/admin/service-requests/" + requestId + "/actions";
        String issue = """
                {"operationId":"%s","action":"ISSUE_PICKUP_CARD","note":"Card provided at counter",
                "issuer":"Counter test","opaqueToken":"counter-token-%s"}
                """.formatted(UUID.randomUUID(), suffix);
        mockMvc.perform(post(actionPath).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(issue))
                .andExpect(status().isForbidden());

        for (String action : List.of("VERIFY_AT_COUNTER", "RECORD_VERIFICATION")) {
            String decision = """
                    {"operationId":"%s","action":"%s","note":"Identity check recorded"}
                    """.formatted(UUID.randomUUID(), action);
            mockMvc.perform(post(actionPath).header("Authorization", admin)
                            .contentType(MediaType.APPLICATION_JSON).content(decision))
                    .andExpect(status().isOk());
        }
        String firstCard = null;
        for (int retry = 0; retry < 2; retry++) {
            String handled = mockMvc.perform(post(actionPath).header("Authorization", admin)
                            .contentType(MediaType.APPLICATION_JSON).content(issue))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.request.status").value("COMPLETED"))
                    .andReturn().getResponse().getContentAsString();
            String cardId = tools.jackson.databind.json.JsonMapper.builder().build()
                    .readTree(handled).path("data").path("request").path("fulfilledCardId").asText();
            if (firstCard == null) firstCard = cardId;
            else assertThat(cardId).isEqualTo(firstCard);
        }
        mockMvc.perform(get("/api/account/v1/me/service-requests").header("Authorization", user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data[0].fulfilledCardId").value(firstCard));
        mockMvc.perform(get("/api/account/v1/admin/service-requests").param("requestId", requestId)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].request.status").value("COMPLETED"));
        mockMvc.perform(get(actionPath).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(3));
        mockMvc.perform(get(actionPath).header("Authorization", user))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/account/v1/me/cards").header("Authorization", user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1));
    }

    private org.springframework.test.web.servlet.ResultActions requestWithToken(String token) throws Exception {
        return mockMvc.perform(get("/test/service-auth").header("Authorization", "Bearer " + token));
    }

    private static String token(KeyPair keyPair, String issuer, String audience, String scope, Instant expiresAt) {
        return token(keyPair, issuer, audience, scope, "onecard-transaction-to-account", expiresAt);
    }

    private static String reviewUserToken(String subject) {
        return reviewUserToken(subject, "onecard.account.review");
    }

    private static String reviewUserToken(String subject, String scope) {
        return roleToken(subject, "onecard-admin", scope);
    }

    private static String portalRoleToken(String subject, String role) {
        return roleToken(subject, role, "");
    }

    private static String roleToken(String subject, String role, String scope) {
        try {
            RSAKey signingJwk = new RSAKey.Builder((RSAPublicKey) SIGNING_KEY.getPublic())
                    .privateKey(SIGNING_KEY.getPrivate()).keyID(KEY_ID).build();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(subject).audience(AUDIENCE)
                    .issueTime(Date.from(Instant.now())).expirationTime(Date.from(Instant.now().plusSeconds(60)))
                    .claim("azp", "review-console").claim("sid", UUID.randomUUID().toString())
                    .claim("typ", "Bearer").claim("scope", scope)
                    .claim("realm_access", Map.of("roles", List.of(role))).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
            jwt.sign(new RSASSASigner(signingJwk));
            return jwt.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to sign test token", exception);
        }
    }

    private static String token(
            KeyPair keyPair, String issuer, String audience, String scope, String clientId, Instant expiresAt) {
        try {
            RSAKey signingJwk = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                    .privateKey(keyPair.getPrivate())
                    .keyID(KEY_ID)
                    .build();
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(issuer)
                    .subject("transaction-service")
                    .audience(audience)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(expiresAt))
                    .claim("azp", clientId)
                    .claim("scope", scope)
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
            jwt.sign(new RSASSASigner(signingJwk));
            return jwt.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to sign test token", exception);
        }
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create test signing key", exception);
        }
    }

    private static String databaseUrl() {
        String url = System.getenv().getOrDefault("ONECARD_ACCOUNT_LEDGER_IT_URL",
                "jdbc:h2:mem:account_security_it;MODE=MySQL;DB_CLOSE_DELAY=-1");
        if (url.startsWith("jdbc:h2:") && !url.toUpperCase().contains("DB_CLOSE_DELAY")) {
            return url + ";DB_CLOSE_DELAY=-1";
        }
        return url;
    }

    private static byte[] readRequestBody(Socket socket) throws IOException {
        var input = socket.getInputStream();
        var headers = new ByteArrayOutputStream();
        int value;
        while ((value = input.read()) != -1) {
            headers.write(value);
            byte[] current = headers.toByteArray();
            int size = current.length;
            if (size >= 4 && current[size - 4] == '\r' && current[size - 3] == '\n'
                    && current[size - 2] == '\r' && current[size - 1] == '\n') {
                break;
            }
        }
        String headerText = headers.toString(StandardCharsets.ISO_8859_1);
        int contentLength = headerText.lines()
                .filter(line -> line.regionMatches(true, 0, "Content-Length:", 0, 15))
                .map(line -> line.substring(15).trim())
                .mapToInt(Integer::parseInt)
                .findFirst()
                .orElseThrow(() -> new IOException("HTTP request has no Content-Length"));
        byte[] body = input.readNBytes(contentLength);
        if (body.length != contentLength) throw new IOException("HTTP request body was incomplete");
        return body;
    }

    @org.springframework.web.bind.annotation.RestController
    static class ProbeController {
        @org.springframework.web.bind.annotation.GetMapping("/test/service-auth")
        String probe() {
            return "authorized";
        }

        @org.springframework.web.bind.annotation.GetMapping("/test/trace-context")
        String traceContext() {
            return MDC.get("traceId");
        }

        @org.springframework.web.bind.annotation.GetMapping("/test/business-error")
        String businessError() {
            throw new BizException("DEMO_CONFLICT", "Demo request could not be completed");
        }

        @org.springframework.web.bind.annotation.PostMapping("/test/validation")
        String validation(@Valid @RequestBody ValidationRequest request) {
            return request.name();
        }

        @org.springframework.web.bind.annotation.GetMapping("/test/unexpected-error")
        String unexpectedError() {
            throw new IllegalStateException("sensitive-token-value");
        }

        private record ValidationRequest(@Pattern(regexp = "approved") String name) {
        }
    }

    private static final class JwksServer implements AutoCloseable {
        private final HttpServer server;

        private JwksServer(KeyPair keyPair) {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                RSAKey publicJwk = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic()).keyID(KEY_ID).build();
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
                throw new IllegalStateException("Unable to start test JWKS endpoint", exception);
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
