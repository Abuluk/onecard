package com.onecard.account.api.dto;

public record ClosureRefundLimitVO(String unusedAmount, String availableAmount, boolean reserved, boolean refundInProgress) { }
