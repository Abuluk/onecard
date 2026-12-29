package com.onecard.transaction.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ConsumptionDiscountRule(UUID id, String name, BigDecimal payPercent, boolean exclusive,
        Instant startsAt, Instant endsAt, Instant createdAt, String createdBy, Instant retiredAt,
        BigDecimal reductionAmount, BigDecimal minimumSpend, Integer windowDays) { }
