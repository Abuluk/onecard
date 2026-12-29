package com.onecard.transaction.entity;

import java.math.BigDecimal;
import java.util.UUID;

public record ConsumptionDiscountQuote(String operationId, BigDecimal originalAmount, BigDecimal discountedAmount,
        UUID ruleId) { }
