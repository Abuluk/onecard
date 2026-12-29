package com.onecard.account.api.dto;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record AccountPostedSpendingVO(UUID accountId, Map<Integer, BigDecimal> amountsByDays) { }
