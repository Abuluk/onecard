package com.onecard.payment.api;

import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotPageVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import feign.Feign;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.cloud.openfeign.support.SpringMvcContract;
import org.springframework.web.bind.annotation.GetMapping;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentReconciliationSnapshotContractTest {

    @Test
    void serializesTheRangeCursorAndWatermarkAsFeignQueryParameters() throws Exception {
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
            Instant from = Instant.parse("2026-12-12T00:00:00Z");
            Instant to = Instant.parse("2026-12-13T00:00:00Z");
            Instant snapshotAt = Instant.parse("2026-12-13T00:00:00Z");
            var paymentId = java.util.UUID.fromString("10000000-0000-4000-8000-000000000001");
            var query = new PaymentReconciliationSnapshotQuery("ALIPAY_PRECREATE_DEV", from, to,
                    paymentId, 200, snapshotAt);
            var page = new PaymentReconciliationSnapshotPageVO(java.util.List.of(), null, false,
                    snapshotAt, to, true);
            PaymentAdapterReconciliationClient client = Feign.builder()
                    .contract(new SpringMvcContract())
                    .decoder((response, type) -> Result.success(page))
                    .target(PaymentAdapterReconciliationClient.class,
                            "http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(client.findSnapshots(query).data()).isSameAs(page);
            assertThat(requestUri.get()).contains("channelId=ALIPAY_PRECREATE_DEV")
                    .contains("from=2026-12-12T00%3A00%3A00Z")
                    .contains("to=2026-12-13T00%3A00%3A00Z")
                    .contains("afterPaymentId=" + paymentId)
                    .contains("limit=200")
                    .contains("snapshotAt=2026-12-13T00%3A00%3A00Z");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void exposesOneVersionedReconciliationSnapshotRouteWithAQueryMap() throws Exception {
        var method = PaymentAdapterReconciliationClient.class.getMethod(
                "findSnapshots", PaymentReconciliationSnapshotQuery.class);

        assertThat(method.getAnnotation(GetMapping.class).value())
                .containsExactly("/reconciliation/snapshots");
        assertThat(method.getParameters()[0].getAnnotation(SpringQueryMap.class)).isNotNull();
    }
}
