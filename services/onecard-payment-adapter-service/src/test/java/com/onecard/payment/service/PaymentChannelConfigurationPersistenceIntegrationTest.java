package com.onecard.payment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.dto.PaymentChannelConfigurationDTO;
import com.onecard.payment.dto.AdminRefundablePaymentQuery;
import com.onecard.payment.mapper.PaymentChannelConfigurationMapper;
import com.onecard.payment.mapper.PaymentAdminMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "onecard.payment.api.enabled=false",
        "onecard.payment.db.enabled=true",
        "PAYMENT_ADAPTER_DB_ENABLED=true",
        "spring.datasource.url=jdbc:h2:mem:payment_channel_configuration_it;MODE=MySQL;DB_CLOSE_DELAY=-1"
})
@ActiveProfiles("test")
class PaymentChannelConfigurationPersistenceIntegrationTest {
    @Autowired
    private PaymentChannelConfigurationMapper mapper;

    @Autowired
    private PaymentChannelConfigurationService service;

    @Autowired
    private PaymentAdminMapper adminMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void persistsChannelUpdatesWithRevisionAndStableCreateRetry() {
        String channelId = "CHANNEL_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        PaymentChannelConfigurationDTO create = request("https://merchant.example.test/gateway.do", null);

        var created = service.save(channelId, create, "admin-1");
        assertThat(created.revision()).isEqualTo(1);
        assertThat(created.createdBy()).isEqualTo("admin-1");
        assertThat(created.updatedBy()).isEqualTo("admin-1");

        PaymentChannelConfigurationDTO update = request("https://merchant.example.test/v2/gateway.do", 1L);
        var updated = service.save(channelId, update, "admin-2");
        assertThat(updated.revision()).isEqualTo(2);
        assertThat(updated.createdBy()).isEqualTo("admin-1");
        assertThat(updated.updatedBy()).isEqualTo("admin-2");
        assertThat(updated.endpointRef()).isEqualTo("https://merchant.example.test/v2/gateway.do");

        var replayed = service.save(channelId, update, "admin-3");
        assertThat(replayed.revision()).isEqualTo(2);
        assertThat(replayed.updatedBy()).isEqualTo("admin-2");
        assertThat(mapper.find(channelId).revision()).isEqualTo(2);
    }

    @Test
    void listsOnlyPostedSuccessfulPaymentsWithRemainingRefundableBalance() {
        Instant now = Instant.now();
        UUID partialRefundPayment = UUID.randomUUID();
        UUID failedPayment = UUID.randomUUID();
        UUID fullyRefundedPayment = UUID.randomUUID();
        String search = "refund-candidate-" + UUID.randomUUID();
        insertPayment(partialRefundPayment, UUID.randomUUID(), "SUCCEEDED", "POSTED", search + "-partial", now);
        insertPayment(failedPayment, UUID.randomUUID(), "FAILED", "NOT_SUBMITTED", search + "-failed", now);
        insertPayment(fullyRefundedPayment, UUID.randomUUID(), "SUCCEEDED", "POSTED", search + "-full", now);
        insertRefund(partialRefundPayment, "20.00", "REFUND_SUCCEEDED", now);
        insertRefund(fullyRefundedPayment, "100.00", "REVERSED", now);

        var page = adminMapper.findRefundablePayments(new AdminRefundablePaymentQuery(search, 0, 20));

        assertThat(page).hasSize(1);
        assertThat(page.getFirst().paymentId()).isEqualTo(partialRefundPayment);
        assertThat(page.getFirst().refundableAmount()).isEqualTo("80.00");
        assertThat(adminMapper.countRefundablePayments(search)).isEqualTo(1);
    }

    private void insertPayment(UUID paymentId, UUID accountId, String platformStatus, String accountStatus,
            String merchantOrderNo, Instant now) {
        jdbc.update("INSERT INTO payment_intent (payment_id, operation_id, account_id, amount, currency, channel_id, "
                        + "merchant_order_no, platform_status, channel_status, account_status, refund_status, "
                        + "clearing_status, request_digest, expires_at, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                paymentId.toString(), "operation-" + paymentId, accountId.toString(), new BigDecimal("100.00"),
                "CNY", "ALIPAY_PRECREATE_DEV", merchantOrderNo, platformStatus, "SUCCEEDED", accountStatus,
                "NOT_REQUESTED", "UNMATCHED", "a".repeat(64), Timestamp.from(now.plusSeconds(300)),
                Timestamp.from(now), Timestamp.from(now));
    }

    private void insertRefund(UUID paymentId, String amount, String status, Instant now) {
        jdbc.update("INSERT INTO payment_refund (refund_id, payment_id, refund_request_no, amount, currency, "
                        + "refund_status, account_status, reason, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), paymentId.toString(), "refund-" + UUID.randomUUID(),
                new BigDecimal(amount), "CNY", status, "POSTED", "test refund", Timestamp.from(now), Timestamp.from(now));
    }

    private static PaymentChannelConfigurationDTO request(String endpointRef, Long revision) {
        return new PaymentChannelConfigurationDTO(PaymentProvider.ALIPAY, "ALIPAY_PRECREATE",
                PaymentEnvironment.SANDBOX, endpointRef, "merchant-sandbox",
                "https://callbacks.example.test/api/payment-adapter/channel/v1/CALLBACK/callbacks",
                "REFUND_BY_REQUEST_NO", "sandbox-settlement-v1", "0.01", false, revision);
    }
}
