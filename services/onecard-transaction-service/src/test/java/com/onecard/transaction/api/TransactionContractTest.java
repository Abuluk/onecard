package com.onecard.transaction.api;

import com.onecard.transaction.api.dto.TransactionCurrencyCode;
import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionDebitDTO;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionContractTest {
    @Test
    void transactionDebitContractOwnsRequestShape() {
        UUID accountId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        TransactionDebitDTO request = new TransactionDebitDTO("operation-1", accountId, cardId, "1.00",
                TransactionCurrencyCode.CNY, "SALE", "source-1");

        assertThat(request.operationId()).isEqualTo("operation-1");
        assertThat(request.accountId()).isEqualTo(accountId);
        assertThat(request.cardId()).isEqualTo(cardId);
        assertThat(request.currency()).isEqualTo(TransactionCurrencyCode.CNY);
    }

    @Test
    void confirmedCreditContractCarriesStableSourceIdentity() {
        UUID accountId = UUID.randomUUID();
        TransactionCreditDTO request = new TransactionCreditDTO("operation-2", accountId, "10.00",
                TransactionCurrencyCode.CNY, "AGGREGATOR", "payment-2");

        assertThat(request.operationId()).isEqualTo("operation-2");
        assertThat(request.accountId()).isEqualTo(accountId);
        assertThat(request.sourceType()).isEqualTo("AGGREGATOR");
        assertThat(request.sourceRef()).isEqualTo("payment-2");
    }
}
