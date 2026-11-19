package com.onecard.risk.service;

import java.math.BigDecimal;

/** Pure evaluation only; callers must atomically reserve usage before acting on PASS. */
final class RiskRuleEvaluator {

    enum Reason {
        PASS, BLACKLISTED, SINGLE_AMOUNT_LIMIT, DAILY_AMOUNT_LIMIT, DAILY_COUNT_LIMIT, DATA_UNAVAILABLE
    }

    record Limits(BigDecimal singleAmount, BigDecimal dailyAmount, long dailyCount) { }

    record Usage(BigDecimal dailyAmount, long dailyCount, boolean blacklisted) { }

    Reason evaluate(Limits accountLimits, Limits cardLimits, BigDecimal amount, Usage account, Usage card) {
        if (!valid(accountLimits) || !valid(cardLimits) || !positiveMoney(amount)
                || !valid(account) || !valid(card)) {
            return Reason.DATA_UNAVAILABLE;
        }
        if (account.blacklisted() || card.blacklisted()) {
            return Reason.BLACKLISTED;
        }
        if (amount.compareTo(accountLimits.singleAmount()) > 0 || amount.compareTo(cardLimits.singleAmount()) > 0) {
            return Reason.SINGLE_AMOUNT_LIMIT;
        }
        if (account.dailyAmount().add(amount).compareTo(accountLimits.dailyAmount()) > 0
                || card.dailyAmount().add(amount).compareTo(cardLimits.dailyAmount()) > 0) {
            return Reason.DAILY_AMOUNT_LIMIT;
        }
        if (account.dailyCount() >= accountLimits.dailyCount() || card.dailyCount() >= cardLimits.dailyCount()) {
            return Reason.DAILY_COUNT_LIMIT;
        }
        return Reason.PASS;
    }

    private boolean valid(Limits limits) {
        return limits != null && nonNegativeMoney(limits.singleAmount())
                && nonNegativeMoney(limits.dailyAmount()) && limits.dailyCount() >= 0;
    }

    private boolean valid(Usage usage) {
        return usage != null && nonNegativeMoney(usage.dailyAmount()) && usage.dailyCount() >= 0;
    }

    private boolean positiveMoney(BigDecimal value) {
        return nonNegativeMoney(value) && value.signum() > 0;
    }

    private boolean nonNegativeMoney(BigDecimal value) {
        return value != null && value.signum() >= 0 && value.stripTrailingZeros().scale() <= 2;
    }
}
