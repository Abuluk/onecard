package com.onecard.account.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountMoneyTest {

    @Test
    void parsesOnlyPositiveCnyAmountsWithTwoDecimalPlacesAndDatabasePrecision() {
        assertThat(AccountMoney.parsePositive("0.01")).isEqualByComparingTo("0.01");
        assertThat(AccountMoney.parsePositive("99999999999999999.99"))
                .isEqualByComparingTo("99999999999999999.99");

        for (String invalid : new String[] {
                "0.00", "-0.01", "1", "1.0", "1.001", "100000000000000000.00", " 1.00", "1e2"
        }) {
            assertThatThrownBy(() -> AccountMoney.parsePositive(invalid))
                    .as("amount %s must be rejected", invalid)
                    .isInstanceOfSatisfying(RuntimeException.class,
                            exception -> assertThat(exception.getMessage()).isNotBlank());
        }
    }

    @Test
    void formatsAmountsAsPlainDecimalStringsWithTwoPlaces() {
        assertThat(AccountMoney.format(new BigDecimal("12.3"))).isEqualTo("12.30");
        assertThat(AccountMoney.format(new BigDecimal("0"))).isEqualTo("0.00");
    }
}
