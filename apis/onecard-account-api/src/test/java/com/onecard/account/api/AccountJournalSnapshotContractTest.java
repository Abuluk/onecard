package com.onecard.account.api;

import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.common.result.Result;
import java.time.Instant;
import java.lang.reflect.Method;
import com.sun.net.httpserver.HttpServer;
import feign.Feign;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.cloud.openfeign.support.SpringMvcContract;

import static org.assertj.core.api.Assertions.assertThat;

class AccountJournalSnapshotContractTest {

    @Test
    void returnsUnavailableInsteadOfAnEmptySuccessfulSnapshotWhenAccountServiceFallsBack() {
        AccountJournalSnapshotQuery query = new AccountJournalSnapshotQuery(
                Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-02T00:00:00Z"),
                null, null, 100, null);

        var result = new AccountServiceFallbackFactory().create(new IllegalStateException("unavailable"))
                .findJournalSnapshots(query);

        assertThat(result.code()).isEqualTo("ACCOUNT_UNAVAILABLE");
        assertThat(result.data()).isNull();
    }

    @Test
    void queryCarriesAStableJournalCursorAndBoundedLimit() {
        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-02T00:00:00Z");
        Instant afterCreatedAt = Instant.parse("2026-12-01T12:00:00Z");
        UUID afterJournalId = UUID.randomUUID();

        AccountJournalSnapshotQuery query = new AccountJournalSnapshotQuery(
                from, to, afterCreatedAt, afterJournalId, 200, to);

        assertThat(query.from()).isEqualTo(from);
        assertThat(query.to()).isEqualTo(to);
        assertThat(query.afterCreatedAt()).isEqualTo(afterCreatedAt);
        assertThat(query.afterJournalId()).isEqualTo(afterJournalId);
        assertThat(query.limit()).isEqualTo(200);
    }

    @Test
    void snapshotClientUsesTheInternalReadRouteAndQueryParameters() throws Exception {
        Method method = AccountServiceClient.class.getMethod("findJournalSnapshots", AccountJournalSnapshotQuery.class);

        assertThat(method.getAnnotation(GetMapping.class).value())
                .containsExactly("/reconciliation/journals");
        assertThat(method.getParameters()[0].getAnnotation(SpringQueryMap.class)).isNotNull();
    }

    @Test
    void serializesTheStableCursorAndInstantRangeAsFeignQueryParameters() throws Exception {
        AtomicReference<String> requestUri = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestUri.set(exchange.getRequestURI().toString());
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.start();
        try {
            Instant from = Instant.parse("2026-12-01T00:00:00Z");
            Instant to = Instant.parse("2026-12-02T00:00:00Z");
            Instant afterCreatedAt = Instant.parse("2026-12-01T12:00:00Z");
            Instant snapshotAt = Instant.parse("2026-12-01T18:00:00Z");
            UUID afterJournalId = UUID.fromString("10000000-0000-4000-8000-000000000001");
            var query = new AccountJournalSnapshotQuery(from, to, afterCreatedAt, afterJournalId, 200, snapshotAt);
            var page = new AccountJournalSnapshotPageVO(java.util.List.of(), null, null, false,
                    snapshotAt, to, true);
            AccountServiceClient client = Feign.builder()
                    .contract(new SpringMvcContract())
                    .decoder((response, type) -> Result.success(page))
                    .target(AccountServiceClient.class, "http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(client.findJournalSnapshots(query).data()).isSameAs(page);
            assertThat(requestUri.get()).contains("from=2026-12-01T00%3A00%3A00Z")
                    .contains("to=2026-12-02T00%3A00%3A00Z")
                    .contains("afterCreatedAt=2026-12-01T12%3A00%3A00Z")
                    .contains("afterJournalId=" + afterJournalId)
                    .contains("snapshotAt=2026-12-01T18%3A00%3A00Z")
                    .contains("limit=200");
        } finally {
            server.stop(0);
        }
    }
}
