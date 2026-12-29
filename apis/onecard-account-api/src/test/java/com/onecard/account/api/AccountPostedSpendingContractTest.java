package com.onecard.account.api;

import com.onecard.account.api.dto.AccountPostedSpendingQuery;
import com.onecard.account.api.dto.AccountPostedSpendingVO;
import com.onecard.common.result.Result;
import feign.Feign;
import feign.Response;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.support.SpringMvcContract;

import static org.assertj.core.api.Assertions.assertThat;

class AccountPostedSpendingContractTest {
    @Test
    void sendsTheCutoffAndMultipleWindowsOnTheScopedReadRoute() {
        var requestUrl = new AtomicReference<String>();
        UUID accountId = UUID.randomUUID();
        var response = new AccountPostedSpendingVO(accountId, Map.of(7, BigDecimal.TEN, 30, BigDecimal.TEN));
        AccountServiceClient client = Feign.builder().contract(new SpringMvcContract())
                .client((request, options) -> {
                    requestUrl.set(request.url());
                    return Response.builder().status(200).request(request).body("{}", StandardCharsets.UTF_8).build();
                })
                .decoder((ignored, type) -> Result.success(response))
                .target(AccountServiceClient.class, "http://localhost");
        var query = new AccountPostedSpendingQuery(Instant.parse("2026-12-29T12:00:00Z"), List.of(7, 30));

        assertThat(client.getPostedSpending(accountId, query).data()).isEqualTo(response);
        assertThat(requestUrl.get()).contains("/accounts/" + accountId + "/posted-spending?")
                .contains("before=2026-12-29T12%3A00%3A00Z").contains("days=7").contains("days=30");
    }

    @Test
    void fallbackReportsUnavailableInsteadOfReturningZeroSpending() {
        var query = new AccountPostedSpendingQuery(Instant.now(), List.of(7));
        var response = new AccountServiceFallbackFactory().create(new IllegalStateException("Unavailable"))
                .getPostedSpending(UUID.randomUUID(), query);
        assertThat(response.code()).isEqualTo("ACCOUNT_UNAVAILABLE");
        assertThat(response.data()).isNull();
    }
}
