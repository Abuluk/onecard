package com.onecard.clearing.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class ClearingBusinessDay {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final Duration LATE_SOURCE_WINDOW = Duration.ofHours(72);

    private ClearingBusinessDay() {
    }

    public static Instant from(LocalDate businessDay) {
        return businessDay.atStartOfDay(ZONE).toInstant();
    }

    public static Instant to(LocalDate businessDay) {
        return businessDay.plusDays(1).atStartOfDay(ZONE).toInstant();
    }

    public static Instant recheckDeadline(LocalDate businessDay) {
        return to(businessDay).plus(LATE_SOURCE_WINDOW);
    }
}
