package com.onecard.account.service;

import com.onecard.common.exception.BizException;
import java.math.BigDecimal;
import java.util.regex.Pattern;

final class AccountMoney {

    private static final Pattern POSITIVE_CNY = Pattern.compile("^(?!0+\\.00$)\\d{1,17}\\.\\d{2}$");

    private AccountMoney() {
    }

    static BigDecimal parsePositive(String value) {
        if (value == null || !POSITIVE_CNY.matcher(value).matches()) {
            throw new BizException("VALIDATION_ERROR", "Amount must be a positive CNY decimal with two places");
        }
        return new BigDecimal(value);
    }

    static String format(BigDecimal value) {
        return value.setScale(2).toPlainString();
    }
}
