package com.onecard.transaction.api;

import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import com.onecard.common.result.Result;
import java.time.Instant;
import java.lang.reflect.Method;
import com.sun.net.httpserver.HttpServer;
import feign.Feign;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.cloud.openfeign.support.SpringMvcContract;
import org.springframework.web.bind.annotation.GetMapping;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionReconciliationContractTest {

    @Test
    void transactionFallbackDoesNotReturnAnEmptySuccessfulPage() {
        TransactionReconciliationQuery query = new TransactionReconciliationQuery(
                Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-02T00:00:00Z"),
                null, null, null, 100, null);

        var result = new TransactionServiceClientFallbackFactory()
                .create(new IllegalStateException("unavailable"))
                .findReconciliationSnapshots(query);

        assertThat(result.code()).isEqualTo("TRANSACTION_UNAVAILABLE");
        assertThat(result.data()).isNull();
    }

    @Test
    void snapshotClientUsesTheInternalReadRouteAndQueryParameters() throws Exception {
        Method method = TransactionServiceClient.class.getMethod(
                "findReconciliationSnapshots", TransactionReconciliationQuery.class);

        assertThat(method.getAnnotation(GetMapping.class).value())
                .containsExactly("/reconciliation/snapshots");
        assertThat(method.getParameters()[0].getAnnotation(SpringQueryMap.class)).isNotNull();
    }

    @Test
    void serializesTheStableTransactionCursorAndRangeAsFeignQueryParameters() throws Exception {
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
            var query = new TransactionReconciliationQuery(from, to, afterCreatedAt,
                    "operation-1", TransactionReconciliationType.DEBIT, 200, snapshotAt);
            var page = new TransactionReconciliationSnapshotPageVO(java.util.List.of(), null, null, null, false,
                    snapshotAt, to, true);
            TransactionServiceClient client = Feign.builder()
                    .contract(new SpringMvcContract())
                    .decoder((response, type) -> Result.success(page))
                    .target(TransactionServiceClient.class, "http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(client.findReconciliationSnapshots(query).data()).isSameAs(page);
            assertThat(requestUri.get()).contains("from=2026-12-01T00%3A00%3A00Z")
                    .contains("to=2026-12-02T00%3A00%3A00Z")
                    .contains("afterCreatedAt=2026-12-01T12%3A00%3A00Z")
                    .contains("afterOperationId=operation-1")
                    .contains("afterRecordType=DEBIT")
                    .contains("snapshotAt=2026-12-01T18%3A00%3A00Z")
                    .contains("limit=200");
        } finally {
            server.stop(0);
        }
    }
}
