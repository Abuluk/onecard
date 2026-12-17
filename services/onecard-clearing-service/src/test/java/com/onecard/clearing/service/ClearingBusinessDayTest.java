package com.onecard.clearing.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClearingBusinessDayTest {

    @Test
    void usesShanghaiMidnightAndASeventyTwoHourRecheckDeadline() {
        LocalDate businessDay = LocalDate.parse("2026-12-12");

        assertThat(ClearingBusinessDay.from(businessDay))
                .isEqualTo(Instant.parse("2026-12-11T16:00:00Z"));
        assertThat(ClearingBusinessDay.to(businessDay))
                .isEqualTo(Instant.parse("2026-12-12T16:00:00Z"));
        assertThat(Duration.between(ClearingBusinessDay.from(businessDay),
                ClearingBusinessDay.to(businessDay))).isEqualTo(Duration.ofDays(1));
        assertThat(ClearingBusinessDay.recheckDeadline(businessDay))
                .isEqualTo(Instant.parse("2026-12-15T16:00:00Z"));
    }
}
