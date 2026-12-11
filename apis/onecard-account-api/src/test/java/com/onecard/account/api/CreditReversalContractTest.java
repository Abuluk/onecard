package com.onecard.account.api;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.ReverseCreditFundsDTO;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CreditReversalContractTest {
    @Test
    void bindsTheRefundToTheOriginalPostedCreditAndStableRefundIdentity() {
        UUID accountId = UUID.randomUUID();
        ReverseCreditFundsDTO request = new ReverseCreditFundsDTO("payment-refund-1", accountId,
                "payment-credit-1", "5.00", CurrencyCode.CNY, "PAYMENT_REFUND", "provider-refund-1", "Confirmed provider refund");

        assertThat(request.accountId()).isEqualTo(accountId);
        assertThat(request.originalOperationId()).isEqualTo("payment-credit-1");
        assertThat(request.operationId()).isEqualTo("payment-refund-1");
    }
}
