package com.onecard.transaction;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.transaction.entity.TransactionDebit.State;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.service.TransactionDebitService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.cloud.openfeign.oauth2.enabled=false"})
@ActiveProfiles("test")
class AccountCommandRecoveryHttpIntegrationTest {
    private static final HttpServer SERVER;
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final AtomicInteger POSTS = new AtomicInteger();
    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SERVER.setExecutor(EXECUTOR);
            SERVER.createContext("/api/account/internal/v1/funds/debit-commands", exchange -> {
                String response;
                int status;
                if ("GET".equals(exchange.getRequestMethod())) {
                    status = 404;
                    response = "{\"code\":\"NOT_FOUND\",\"message\":\"No command yet\",\"data\":null}";
                } else {
                    POSTS.incrementAndGet();
                    var request = JsonMapper.builder().build().readTree(exchange.getRequestBody().readAllBytes());
                    status = 200;
                    response = "{\"code\":\"SUCCESS\",\"message\":\"success\",\"data\":{\"operationId\":\""
                            + request.get("operationId").asString() + "\",\"accountId\":\""
                            + request.get("accountId").asString() + "\",\"amount\":\"1.00\",\"currency\":\"CNY\","
                            + "\"status\":\"POSTED\",\"reason\":null,\"journalId\":\""
                            + UUID.randomUUID() + "\"}}";
                }
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            SERVER.start();
        } catch (java.io.IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
    @Autowired private TransactionDebitService service;
    @Autowired private TransactionDebitMapper mapper;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.cloud.openfeign.client.config.onecard-account-service.url",
                () -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
        properties.add("service.auth-test-target-url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
        properties.add("spring.datasource.url", () -> "jdbc:h2:mem:missing_command;MODE=MySQL;DB_CLOSE_DELAY=-1");
    }

    @AfterAll
    static void closeServer() {
        SERVER.stop(0);
        EXECUTOR.shutdownNow();
    }

    @Test
    void missingCommandQueriesCannotOpenTheBreakerAndPreventSameKeySubmission() {
        for (int i = 0; i < 8; i++) {
            String operation = "missing-" + UUID.randomUUID();
            service.register(new DebitFundsDTO(operation, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                    CurrencyCode.CNY, "TEST", operation));
            assertThat(mapper.transition(operation, State.RISK_PENDING, State.DEBIT_UNKNOWN, null, null, null, Instant.now()))
                    .isTrue();
            var recovered = service.advance(operation);
            assertThat(recovered.state()).as("Recovered operation %s", operation).isEqualTo(State.POSTED_PENDING_CONFIRMATION);
            assertThat(recovered.journalId()).isNotNull();
        }
        assertThat(POSTS.get()).isEqualTo(8);
    }
}
