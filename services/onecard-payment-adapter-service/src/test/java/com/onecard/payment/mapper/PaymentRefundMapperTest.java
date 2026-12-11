package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentRefundStatus;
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

class PaymentRefundMapperTest {
    private JdbcTemplate jdbc;
    private PaymentRefundMapper refunds;

    @BeforeEach
    void setUp() {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
        refunds = new PaymentRefundMapper(jdbc);
    }

    @Test
    void aggregateStatusReportsOnlyFullyReversedWhenThePaymentAmountWasReturned() {
        UUID paymentId = addPayment("1.00");
        addRefund(paymentId, "0.40", PaymentRefundStatus.REVERSED);
        addRefund(paymentId, "0.60", PaymentRefundStatus.REVERSED);

        assertThat(refunds.aggregateStatus(paymentId, new BigDecimal("1.00")))
                .isEqualTo(PaymentRefundStatus.REVERSED);
    }

    @Test
    void aggregateStatusReportsPartialAndPendingRefunds() {
        UUID partialPaymentId = addPayment("1.00");
        addRefund(partialPaymentId, "0.40", PaymentRefundStatus.REVERSED);
        assertThat(refunds.aggregateStatus(partialPaymentId, new BigDecimal("1.00")))
                .isEqualTo(PaymentRefundStatus.REFUND_SUCCEEDED);

        UUID pendingPaymentId = addPayment("1.00");
        addRefund(pendingPaymentId, "0.40", PaymentRefundStatus.REVERSED);
        addRefund(pendingPaymentId, "0.60", PaymentRefundStatus.REFUND_PENDING);
        assertThat(refunds.aggregateStatus(pendingPaymentId, new BigDecimal("1.00")))
                .isEqualTo(PaymentRefundStatus.REFUND_PENDING);
    }

    private UUID addPayment(String amount) {
        UUID paymentId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        jdbc.update("INSERT INTO payment_intent (payment_id, operation_id, account_id, amount, currency, channel_id, "
                        + "merchant_order_no, platform_status, channel_status, account_status, refund_status, "
                        + "clearing_status, request_digest, expires_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                paymentId.toString(), "op-" + paymentId, UUID.randomUUID().toString(), new BigDecimal(amount), "CNY",
                "ALIPAY_PRECREATE_DEV", "order-" + paymentId, "SUCCEEDED", "SUCCEEDED", "POSTED", "NOT_REQUESTED",
                "UNMATCHED", "a".repeat(64), Timestamp.from(now.plusSeconds(300)), Timestamp.from(now),
                Timestamp.from(now));
        return paymentId;
    }

    private void addRefund(UUID paymentId, String amount, PaymentRefundStatus status) {
        UUID refundId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-11T00:00:00Z");
        jdbc.update("INSERT INTO payment_refund (refund_id, payment_id, refund_request_no, amount, currency, "
                        + "refund_status, account_status, reason, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                refundId.toString(), paymentId.toString(), "refund-" + refundId, new BigDecimal(amount), "CNY",
                status.name(), status == PaymentRefundStatus.REVERSED ? "POSTED" : "NOT_SUBMITTED", "test",
                Timestamp.from(now), Timestamp.from(now));
    }
}
