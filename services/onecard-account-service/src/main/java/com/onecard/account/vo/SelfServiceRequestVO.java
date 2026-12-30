package com.onecard.account.vo;

import com.onecard.account.dto.SelfServiceRequestType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record SelfServiceRequestVO(
        UUID requestId,
        SelfServiceRequestType requestType,
        String detail,
        String status,
        String pickupLocation,
        LocalDate pickupDate,
        Instant createdAt,
        String resultNote,
        UUID fulfilledCardId) {
    public SelfServiceRequestVO(UUID requestId, SelfServiceRequestType requestType, String detail, String status,
            String pickupLocation, LocalDate pickupDate, Instant createdAt) {
        this(requestId, requestType, detail, status, pickupLocation, pickupDate, createdAt, null, null);
    }
}
