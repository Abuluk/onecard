package com.onecard.payment.dto;

import com.onecard.payment.api.dto.PaymentPlatformStatus;
import java.util.UUID;

public record AdminRechargeOrderQuery(UUID accountId, PaymentPlatformStatus status, int page, int size) { }
