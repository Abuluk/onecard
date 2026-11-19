package com.onecard.account.vo;

import java.util.UUID;

public record ReviewHoldVO(String operationId, UUID reservationId, String reservationStatus) { }
