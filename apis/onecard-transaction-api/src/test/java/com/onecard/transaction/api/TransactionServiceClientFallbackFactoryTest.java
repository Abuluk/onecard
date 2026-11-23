package com.onecard.transaction.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionServiceClientFallbackFactoryTest {
    @Test
    void debitAndCreditFallbacksKeepOperationsUnresolved() {
        TransactionServiceClient client = new TransactionServiceClientFallbackFactory()
                .create(new IllegalStateException("service unavailable"));

        var debit = client.submitDebit(null);
        var credit = client.submitCredit(null);

        assertThat(debit.code()).isEqualTo("TRANSACTION_UNAVAILABLE");
        assertThat(debit.data()).isNull();
        assertThat(credit.code()).isEqualTo("TRANSACTION_UNAVAILABLE");
        assertThat(credit.data()).isNull();
    }
}
