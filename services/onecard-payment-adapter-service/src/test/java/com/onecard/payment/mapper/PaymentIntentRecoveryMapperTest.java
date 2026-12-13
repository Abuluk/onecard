package com.onecard.payment.mapper;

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

class PaymentIntentRecoveryMapperTest {
    private JdbcTemplate jdbc;
    private PaymentIntentMapper payments;
    private PaymentChannelAttemptMapper attempts;

    @BeforeEach
    void setUp() {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
        payments = new PaymentIntentMapper(jdbc);
        attempts = new PaymentChannelAttemptMapper(jdbc);
    }

    @Test
    void delaysProviderRecoveryUntilThirtySecondsAfterThePreviousQueryAttempt() {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        UUID eligible = addPendingPayment(now.minusSeconds(600));
        UUID tooRecent = addPendingPayment(now.minusSeconds(600));
        attempts.begin(eligible, "PAYMENT_QUERY", "eligible-order", now.minusSeconds(31));
        attempts.begin(tooRecent, "PAYMENT_QUERY", "recent-order", now.minusSeconds(29));

        assertThat(payments.nextProviderRecoveryBatch(now.minusSeconds(30), 10)).containsExactly(eligible);
    }

    private UUID addPendingPayment(Instant updatedAt) {
        UUID paymentId = UUID.randomUUID();
        jdbc.update("INSERT INTO payment_intent (payment_id, operation_id, account_id, amount, currency, channel_id, "
                        + "merchant_order_no, platform_status, channel_status, account_status, refund_status, "
                        + "clearing_status, request_digest, expires_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                paymentId.toString(), "op-" + paymentId, UUID.randomUUID().toString(), new BigDecimal("0.01"),
                "CNY", "ALIPAY_PRECREATE_DEV", "order-" + paymentId, "PENDING", "ACCEPTED", "NOT_SUBMITTED",
                "NOT_REQUESTED", "UNMATCHED", "a".repeat(64), Timestamp.from(updatedAt.plusSeconds(300)),
                Timestamp.from(updatedAt), Timestamp.from(updatedAt));
        return paymentId;
    }
}
