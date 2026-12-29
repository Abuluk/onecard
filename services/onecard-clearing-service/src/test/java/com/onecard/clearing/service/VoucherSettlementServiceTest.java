package com.onecard.clearing.service;

import com.onecard.clearing.dto.CreateVoucherSettlementBatchDTO;
import com.onecard.clearing.dto.RecordVoucherSettlementPaymentDTO;
import com.onecard.clearing.mapper.ClearingMerchantMapper;
import com.onecard.clearing.mapper.VoucherSettlementMapper;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotPageVO;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotQuery;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VoucherSettlementServiceTest {

    @Test
    void groupsVoucherRedemptionsAndKeepsOfflinePaymentsAcrossRevisions() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:voucher_settlement_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        createSchema(jdbc);
        ClearingMerchantMapper merchants = new ClearingMerchantMapper(jdbc);
        merchants.create("DINING-01", "一号食堂", "餐饮", "东区", "campus", "pos-01", "一号窗口",
                UUID.randomUUID().toString(), "a".repeat(64), "admin-a");
        merchants.saveTerminal("DINING-01", "campus", "pos-02", "二号窗口", UUID.randomUUID().toString(),
                "b".repeat(64), "admin-a", "第二窗口登记");

        LocalDate businessDay = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1);
        Instant from = ClearingBusinessDay.from(businessDay);
        Instant to = ClearingBusinessDay.to(businessDay);
        Instant snapshotAt = Instant.now();
        List<VoucherRedemptionSnapshotVO> initialItems = List.of(
                redemption("campus", "pos-01", "10.00", "3.00", "7.00", from.plusSeconds(3600), snapshotAt),
                redemption("campus", "pos-02", "5.00", "5.00", "0.00", from.plusSeconds(7200), snapshotAt));
        List<VoucherRedemptionSnapshotVO> revisedItems = List.of(
                redemption("campus", "pos-02", "5.00", "5.00", "0.00", from.plusSeconds(7200), snapshotAt));
        AtomicInteger reads = new AtomicInteger();
        ReconciliationSourceSnapshotService sources = mock(ReconciliationSourceSnapshotService.class);
        when(sources.voucherRedemptions(any(VoucherRedemptionSnapshotQuery.class))).thenAnswer(invocation -> {
            VoucherRedemptionSnapshotQuery query = invocation.getArgument(0);
            List<VoucherRedemptionSnapshotVO> sourceItems = reads.incrementAndGet() == 1 ? initialItems : revisedItems;
            return new VoucherRedemptionSnapshotPageVO(sourceItems, query.snapshotAt() == null
                    ? snapshotAt : query.snapshotAt(), to, true, null, null, false);
        });
        VoucherSettlementService service = new VoucherSettlementService(new VoucherRedemptionSnapshotReader(sources),
                new VoucherSettlementMapper(jdbc));

        var first = service.create(new CreateVoucherSettlementBatchDTO(UUID.randomUUID(), businessDay, null, null),
                "finance-a");
        assertThat(first.sourceCount()).isEqualTo(2);
        assertThat(first.merchantCount()).isEqualTo(2);
        assertThat(first.totalPurchaseAmount()).isEqualTo("15.00");
        assertThat(first.totalVoucherAmount()).isEqualTo("8.00");
        assertThat(first.totalAccountAmount()).isEqualTo("7.00");
        var firstItem = service.items(first.batchId(), 0, 20).items().getFirst();
        assertThat(firstItem.windowName()).isEqualTo("一号窗口");
        assertThat(firstItem.voucherAmount()).isEqualTo("3.00");

        service.recordPayment(firstItem.itemId(), new RecordVoucherSettlementPaymentDTO(UUID.randomUUID(),
                new BigDecimal("3.00"), "BANK-REF-001", Instant.now(), "财务线下转账凭证"), "finance-b");
        var second = service.create(new CreateVoucherSettlementBatchDTO(UUID.randomUUID(), businessDay,
                first.batchId(), "来源流水复核"), "finance-a");

        assertThat(second.revision()).isEqualTo(1);
        assertThat(second.supersedesBatchId()).isEqualTo(first.batchId());
        assertThat(second.totalPaidAmount()).isEqualTo("3.00");
        var revisedRows = service.items(second.batchId(), 0, 20).items();
        assertThat(revisedRows).hasSize(2);
        var removedTerminalItem = revisedRows.getFirst();
        assertThat(removedTerminalItem.terminalId()).isEqualTo("pos-01");
        assertThat(removedTerminalItem.originItemId()).isEqualTo(firstItem.itemId());
        assertThat(removedTerminalItem.voucherAmount()).isEqualTo("0.00");
        assertThat(removedTerminalItem.paidAmount()).isEqualTo("3.00");
        assertThat(removedTerminalItem.status()).isEqualTo("OVERPAID");
        assertThat(revisedRows.getLast().terminalId()).isEqualTo("pos-02");
        assertThat(revisedRows.getLast().voucherAmount()).isEqualTo("5.00");
        assertThat(second.totalVoucherAmount()).isEqualTo("5.00");
        assertThat(service.payments(second.batchId())).hasSize(1);
        assertThat(service.list(businessDay, 0, 20).items()).hasSize(2);
        assertThat(merchants.auditPage(0, 20).items()).hasSize(5);
    }

    private static VoucherRedemptionSnapshotVO redemption(String tenantId, String terminalId,
            String purchase, String voucher, String account,
            Instant occurredAt, Instant redeemedAt) {
        return new VoucherRedemptionSnapshotVO(UUID.randomUUID(), UUID.randomUUID().toString(), UUID.randomUUID(),
                "VCH-1", "餐券", UUID.randomUUID(), tenantId, terminalId, purchase, voucher, account, "CNY",
                occurredAt, redeemedAt);
    }

    private static void createSchema(JdbcTemplate jdbc) {
        jdbc.execute("CREATE TABLE clearing_merchant (merchant_id VARCHAR(64) PRIMARY KEY, name VARCHAR(128), "
                + "category VARCHAR(64), area VARCHAR(128), status VARCHAR(16), create_operation_id VARCHAR(128), "
                + "create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE clearing_merchant_terminal (tenant_id VARCHAR(64), terminal_id VARCHAR(128), "
                + "merchant_id VARCHAR(64), window_name VARCHAR(128), status VARCHAR(16), update_operation_id VARCHAR(128), "
                + "create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "PRIMARY KEY (tenant_id, terminal_id))");
        jdbc.execute("CREATE TABLE clearing_admin_audit (audit_id CHAR(36) PRIMARY KEY, operation_id VARCHAR(128) UNIQUE, "
                + "request_hash CHAR(64), actor_subject VARCHAR(256), action VARCHAR(64), entity_type VARCHAR(32), "
                + "entity_id VARCHAR(128), reason VARCHAR(512), outcome VARCHAR(16), "
                + "create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE reconciliation_difference_review (review_id CHAR(36) PRIMARY KEY, import_id CHAR(36), "
                + "difference_id CHAR(36), record_type VARCHAR(32), review_round INTEGER, disposition VARCHAR(32), "
                + "review_status VARCHAR(32), reviewer_subject VARCHAR(256), reviewer_comment VARCHAR(2000), "
                + "approver_subject VARCHAR(256), approver_comment VARCHAR(2000), create_time TIMESTAMP, update_time TIMESTAMP)");
        jdbc.execute("CREATE TABLE voucher_settlement_batch (batch_id CHAR(36) PRIMARY KEY, operation_id VARCHAR(128) UNIQUE, "
                + "business_day DATE, revision INTEGER, supersedes_batch_id CHAR(36), snapshot_at TIMESTAMP, "
                + "source_count INTEGER, source_sha256 CHAR(64), total_purchase_amount DECIMAL(19,2), "
                + "total_voucher_amount DECIMAL(19,2), total_account_amount DECIMAL(19,2), status VARCHAR(32), "
                + "created_by VARCHAR(256), recheck_reason VARCHAR(512), create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE voucher_settlement_item (item_id CHAR(36) PRIMARY KEY, origin_item_id CHAR(36), "
                + "batch_id CHAR(36), merchant_id VARCHAR(64), tenant_id VARCHAR(64), terminal_id VARCHAR(128), "
                + "window_name VARCHAR(128), redemption_count INTEGER, purchase_amount DECIMAL(19,2), "
                + "voucher_amount DECIMAL(19,2), account_amount DECIMAL(19,2), create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE voucher_settlement_payment (payment_id CHAR(36) PRIMARY KEY, operation_id VARCHAR(128) UNIQUE, "
                + "batch_id CHAR(36), origin_item_id CHAR(36), amount DECIMAL(19,2), payment_reference VARCHAR(128), "
                + "paid_by VARCHAR(256), paid_at TIMESTAMP, comment VARCHAR(512), create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
    }
}
