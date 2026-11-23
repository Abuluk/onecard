package com.onecard.payment.api;

import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentCreditContractTest {
    @Test
    void confirmationKeepsTheStablePaymentSourceIdentity() {
        PaymentCreditConfirmationDTO value = new PaymentCreditConfirmationDTO("payment-1", UUID.randomUUID(),
                "5.00", PaymentCreditCurrency.CNY, "AGGREGATOR", "channel-1");

        assertThat(value.operationId()).isEqualTo("payment-1");
        assertThat(value.sourceRef()).isEqualTo("channel-1");
        assertThat(value.currency()).isEqualTo(PaymentCreditCurrency.CNY);
    }
}
