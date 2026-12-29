package com.onecard.transaction.vo;

import com.onecard.transaction.entity.ConsumptionDiscountRule;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ConsumptionDiscountVO(UUID id, String name, String payPercent, boolean exclusive,
        Instant startsAt, Instant endsAt, String status, boolean canEnable,
        String reductionAmount, String minimumSpend, Integer windowDays) {
    public static ConsumptionDiscountVO from(ConsumptionDiscountRule rule, Instant now) {
        String status = "ACTIVE";
        if (rule.retiredAt() != null) status = "RETIRED";
        else if (rule.endsAt() != null && !rule.endsAt().isAfter(now)) status = "ENDED";
        else if (rule.startsAt().isAfter(now)) status = "SCHEDULED";
        boolean canEnable = rule.retiredAt() != null && (rule.endsAt() == null || rule.endsAt().isAfter(now));
        return new ConsumptionDiscountVO(rule.id(), rule.name(), amount(rule.payPercent()), rule.exclusive(),
                rule.startsAt(), rule.endsAt(), status, canEnable, amount(rule.reductionAmount()),
                amount(rule.minimumSpend()), rule.windowDays());
    }

    private static String amount(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
