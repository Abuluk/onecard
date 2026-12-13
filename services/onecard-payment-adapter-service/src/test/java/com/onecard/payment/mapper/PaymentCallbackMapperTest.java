package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.entity.PaymentCallbackEvent;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentCallbackMapperTest {
    private PaymentCallbackMapper callbacks;

    @BeforeEach
    void setUp() {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        callbacks = new PaymentCallbackMapper(new JdbcTemplate(source));
    }

    @Test
    void countsOnlyCallbacksWaitingForRecovery() {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        callbacks.insert(callback("RECEIVED", now));
        callbacks.insert(callback("ACCOUNT_UNKNOWN", now.plusSeconds(1)));
        PaymentCallbackEvent processed = callback("RECEIVED", now.plusSeconds(2));
        callbacks.insert(processed);
        callbacks.markProcessed(processed.callbackId(), "PROCESSED", now.plusSeconds(3));

        assertThat(callbacks.countPending()).isEqualTo(2);
    }

    private static PaymentCallbackEvent callback(String processingStatus, Instant now) {
        return new PaymentCallbackEvent(UUID.randomUUID(), "ALIPAY_PRECREATE_DEV", "notify-" + now.getEpochSecond(),
                PaymentCallbackEventType.PAYMENT, "provider-trade-1", UUID.randomUUID(), null,
                new BigDecimal("0.01"), PaymentCreditCurrency.CNY, "SUCCESS", "a".repeat(64),
                "nonce-" + now.getEpochSecond(), "VERIFIED", processingStatus, now, now);
    }
}
