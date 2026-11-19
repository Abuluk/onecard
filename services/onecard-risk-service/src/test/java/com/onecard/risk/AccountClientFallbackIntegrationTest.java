package com.onecard.risk;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class AccountClientFallbackIntegrationTest {
    private static final AtomicLong DELAY = new AtomicLong();
    private static final HttpServer SERVER = server();

    @Autowired
    private AccountServiceClient client;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.openfeign.oauth2.enabled", () -> false);
        registry.add("spring.cloud.openfeign.client.config.onecard-account-service.url",
                () -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
        registry.add("spring.cloud.openfeign.client.config.onecard-account-service.connectTimeout", () -> 500);
        registry.add("spring.cloud.openfeign.client.config.onecard-account-service.readTimeout", () -> 150);
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    @Test
    void downstreamErrorAndReadTimeoutReturnUnavailable() {
        DELAY.set(0);
        assertThat(client.getAccount(UUID.randomUUID()).code()).isEqualTo("ACCOUNT_UNAVAILABLE");
        DELAY.set(500);
        assertThat(client.getCard(UUID.randomUUID()).code()).isEqualTo("ACCOUNT_UNAVAILABLE");
    }

    @Test
    void debitCommandErrorAndTimeoutRemainUnavailable() {
        var debit = new DebitFundsDTO("fallback-command", UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "TERMINAL", "fallback-source");
        DELAY.set(0);
        assertThat(client.submitDebitCommand(debit).code()).isEqualTo("ACCOUNT_UNAVAILABLE");
        DELAY.set(500);
        assertThat(client.getDebitCommand(debit.operationId()).code()).isEqualTo("ACCOUNT_UNAVAILABLE");
    }

    private static HttpServer server() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                try {
                    Thread.sleep(DELAY.get());
                    byte[] body = "unavailable".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(503, body.length);
                    try (var stream = exchange.getResponseBody()) {
                        stream.write(body);
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (IOException exception) {
                    org.slf4j.LoggerFactory.getLogger(AccountClientFallbackIntegrationTest.class)
                            .debug("Account test client disconnected", exception);
                    exchange.close();
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to start account test server", exception);
        }
    }
}
