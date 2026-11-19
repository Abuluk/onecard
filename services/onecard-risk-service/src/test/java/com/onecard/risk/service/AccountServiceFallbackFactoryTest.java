package com.onecard.risk.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.AccountServiceFallbackFactory;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AccountServiceFallbackFactoryTest {
    @Test
    void accountReadsAndWritesReturnFailureWhenDownstreamIsUnavailable() {
        AccountServiceClient client = new AccountServiceFallbackFactory().create(new IllegalStateException("timeout"));
        assertThat(client.getAccount(UUID.randomUUID()).code()).isEqualTo("ACCOUNT_UNAVAILABLE");
        assertThat(client.getCard(UUID.randomUUID()).data()).isNull();
        assertThat(client.debit(null).code()).isEqualTo("ACCOUNT_UNAVAILABLE");
    }
}
