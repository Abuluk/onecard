package com.onecard.clearing.vo;

import java.time.Instant;

public record ClearingMerchantVO(String merchantId, String name, String category, String area, String status,
        long windowCount, Instant createdAt, Instant updatedAt) {
}
