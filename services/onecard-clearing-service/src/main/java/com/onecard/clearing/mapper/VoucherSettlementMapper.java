package com.onecard.clearing.mapper;

import com.onecard.clearing.vo.VoucherSettlementBatchPageVO;
import com.onecard.clearing.vo.VoucherSettlementBatchVO;
import com.onecard.clearing.vo.VoucherSettlementItemPageVO;
import com.onecard.clearing.vo.VoucherSettlementItemVO;
import com.onecard.clearing.vo.VoucherSettlementPaymentVO;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherSettlementMapper {
    private static final String BATCH_COLUMNS = "batch_id, operation_id, business_day, revision, supersedes_batch_id, "
            + "snapshot_at, source_count, source_sha256, total_purchase_amount, total_voucher_amount, "
            + "total_account_amount, status, created_by, recheck_reason, create_time, "
            + "(SELECT COUNT(*) FROM voucher_settlement_item i WHERE i.batch_id = b.batch_id) AS merchant_count, "
            + "(SELECT COALESCE(SUM(p.amount), 0) FROM voucher_settlement_payment p "
            + "JOIN voucher_settlement_item i ON i.origin_item_id = p.origin_item_id "
            + "WHERE i.batch_id = b.batch_id) AS total_paid_amount";
    private final JdbcTemplate jdbc;

    public VoucherSettlementMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Operation findOperation(String operationId) {
        List<Operation> rows = jdbc.query("SELECT request_hash, action, entity_type, entity_id "
                        + "FROM clearing_admin_audit WHERE operation_id = ?",
                (rs, row) -> new Operation(rs.getString("request_hash"), rs.getString("action"),
                        rs.getString("entity_type"), rs.getString("entity_id")), operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public VoucherSettlementBatchVO latest(LocalDate businessDay) {
        List<VoucherSettlementBatchVO> rows = jdbc.query("SELECT " + BATCH_COLUMNS
                        + " FROM voucher_settlement_batch b WHERE business_day = ? ORDER BY revision DESC LIMIT 1",
                (rs, row) -> mapBatch(rs),
                businessDay);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public VoucherSettlementBatchVO latestForUpdate(LocalDate businessDay) {
        List<String> rows = jdbc.query("SELECT batch_id FROM voucher_settlement_batch WHERE business_day = ? "
                        + "ORDER BY revision DESC LIMIT 1 FOR UPDATE",
                (rs, row) -> rs.getString("batch_id"), businessDay);
        return rows.isEmpty() ? null : batch(UUID.fromString(rows.getFirst()));
    }

    public void lockBatch(UUID batchId) {
        jdbc.query("SELECT batch_id FROM voucher_settlement_batch WHERE batch_id = ? FOR UPDATE", rs -> null,
                batchId.toString());
    }

    public VoucherSettlementBatchVO batch(UUID batchId) {
        List<VoucherSettlementBatchVO> rows = jdbc.query("SELECT " + BATCH_COLUMNS
                        + " FROM voucher_settlement_batch b WHERE batch_id = ?",
                (rs, row) -> mapBatch(rs), batchId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public VoucherSettlementBatchPageVO page(LocalDate businessDay, int page, int size) {
        List<VoucherSettlementBatchVO> items = jdbc.query("SELECT " + BATCH_COLUMNS
                        + " FROM voucher_settlement_batch b WHERE (? IS NULL OR business_day = ?) "
                        + "ORDER BY business_day DESC, revision DESC LIMIT ? OFFSET ?",
                (rs, row) -> mapBatch(rs),
                businessDay, businessDay, size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_settlement_batch "
                        + "WHERE (? IS NULL OR business_day = ?)", Long.class, businessDay, businessDay);
        return new VoucherSettlementBatchPageVO(items, page, size, total == null ? 0 : total);
    }

    public MerchantTerminal merchantTerminal(String tenantId, String terminalId) {
        List<MerchantTerminal> rows = jdbc.query("SELECT t.merchant_id, t.window_name, t.status AS terminal_status, "
                        + "m.status AS merchant_status, m.name AS merchant_name FROM clearing_merchant_terminal t "
                        + "JOIN clearing_merchant m ON m.merchant_id = t.merchant_id "
                        + "WHERE t.tenant_id = ? AND t.terminal_id = ?",
                (rs, row) -> new MerchantTerminal(rs.getString("merchant_id"), rs.getString("window_name"),
                        rs.getString("terminal_status"), rs.getString("merchant_status"),
                        rs.getString("merchant_name")), tenantId, terminalId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void insertBatch(UUID batchId, String operationId, LocalDate businessDay, int revision,
            UUID supersedesBatchId, Instant snapshotAt, int sourceCount, String sourceSha256,
            BigDecimal purchaseAmount, BigDecimal voucherAmount, BigDecimal accountAmount, String actor,
            String recheckReason) {
        jdbc.update("INSERT INTO voucher_settlement_batch (batch_id, operation_id, business_day, revision, "
                        + "supersedes_batch_id, snapshot_at, source_count, source_sha256, total_purchase_amount, "
                        + "total_voucher_amount, total_account_amount, status, created_by, recheck_reason) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'READY', ?, ?)",
                batchId.toString(), operationId, businessDay, revision,
                supersedesBatchId == null ? null : supersedesBatchId.toString(), Timestamp.from(snapshotAt),
                sourceCount, sourceSha256, purchaseAmount, voucherAmount, accountAmount, actor, recheckReason);
    }

    public void insertItem(UUID itemId, UUID originItemId, UUID batchId, String merchantId, String tenantId,
            String terminalId, String windowName, int redemptionCount, BigDecimal purchaseAmount,
            BigDecimal voucherAmount, BigDecimal accountAmount) {
        jdbc.update("INSERT INTO voucher_settlement_item (item_id, origin_item_id, batch_id, merchant_id, tenant_id, "
                        + "terminal_id, window_name, redemption_count, purchase_amount, voucher_amount, account_amount) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", itemId.toString(), originItemId.toString(),
                batchId.toString(), merchantId, tenantId, terminalId, windowName, redemptionCount, purchaseAmount,
                voucherAmount, accountAmount);
    }

    public HistoricalTerminal historicalTerminal(UUID batchId, String tenantId, String terminalId) {
        List<HistoricalTerminal> rows = jdbc.query("SELECT item_id, origin_item_id, merchant_id, window_name "
                        + "FROM voucher_settlement_item WHERE batch_id = ? AND tenant_id = ? AND terminal_id = ?",
                (rs, row) -> new HistoricalTerminal(UUID.fromString(rs.getString("item_id")),
                        UUID.fromString(rs.getString("origin_item_id")), rs.getString("merchant_id"),
                        rs.getString("window_name"), rs.getString("tenant_id"), rs.getString("terminal_id")),
                batchId.toString(), tenantId, terminalId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<HistoricalTerminal> historicalTerminals(UUID batchId) {
        return jdbc.query("SELECT item_id, origin_item_id, merchant_id, window_name, tenant_id, terminal_id "
                        + "FROM voucher_settlement_item WHERE batch_id = ? ORDER BY tenant_id, terminal_id",
                (rs, row) -> new HistoricalTerminal(UUID.fromString(rs.getString("item_id")),
                        UUID.fromString(rs.getString("origin_item_id")), rs.getString("merchant_id"),
                        rs.getString("window_name"), rs.getString("tenant_id"), rs.getString("terminal_id")),
                batchId.toString());
    }

    public VoucherSettlementItemPageVO items(UUID batchId, int page, int size) {
        List<VoucherSettlementItemVO> rows = jdbc.query("SELECT i.item_id, i.origin_item_id, i.batch_id, "
                        + "i.merchant_id, m.name AS merchant_name, i.tenant_id, i.terminal_id, i.window_name, "
                        + "i.redemption_count, i.purchase_amount, i.voucher_amount, i.account_amount, "
                        + "COALESCE(p.paid_amount, 0) AS paid_amount FROM voucher_settlement_item i "
                        + "JOIN clearing_merchant m ON m.merchant_id = i.merchant_id "
                        + "LEFT JOIN (SELECT origin_item_id, SUM(amount) AS paid_amount "
                        + "FROM voucher_settlement_payment GROUP BY origin_item_id) p ON p.origin_item_id = i.origin_item_id "
                        + "WHERE i.batch_id = ? ORDER BY m.name, i.window_name, i.tenant_id, i.terminal_id LIMIT ? OFFSET ?",
                (rs, row) -> mapItem(rs), batchId.toString(), size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_settlement_item WHERE batch_id = ?",
                Long.class, batchId.toString());
        return new VoucherSettlementItemPageVO(rows, page, size, total == null ? 0 : total);
    }

    public VoucherSettlementItemVO item(UUID itemId) {
        List<VoucherSettlementItemVO> rows = jdbc.query("SELECT i.item_id, i.origin_item_id, i.batch_id, "
                        + "i.merchant_id, m.name AS merchant_name, i.tenant_id, i.terminal_id, i.window_name, "
                        + "i.redemption_count, i.purchase_amount, i.voucher_amount, i.account_amount, "
                        + "COALESCE(p.paid_amount, 0) AS paid_amount FROM voucher_settlement_item i "
                        + "JOIN clearing_merchant m ON m.merchant_id = i.merchant_id "
                        + "LEFT JOIN (SELECT origin_item_id, SUM(amount) AS paid_amount "
                        + "FROM voucher_settlement_payment GROUP BY origin_item_id) p ON p.origin_item_id = i.origin_item_id "
                        + "WHERE i.item_id = ?",
                (rs, row) -> mapItem(rs), itemId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void lockOriginItem(UUID originItemId) {
        jdbc.query("SELECT item_id FROM voucher_settlement_item WHERE item_id = ? FOR UPDATE", rs -> null,
                originItemId.toString());
    }

    public BigDecimal paidAmount(UUID originItemId) {
        BigDecimal paid = jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM voucher_settlement_payment "
                + "WHERE origin_item_id = ?", BigDecimal.class, originItemId.toString());
        return paid == null ? BigDecimal.ZERO : paid;
    }

    public void insertPayment(UUID paymentId, String operationId, UUID batchId, UUID originItemId,
            BigDecimal amount, String paymentReference, String actor, Instant paidAt, String comment) {
        jdbc.update("INSERT INTO voucher_settlement_payment (payment_id, operation_id, batch_id, origin_item_id, "
                        + "amount, payment_reference, paid_by, paid_at, comment) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                paymentId.toString(), operationId, batchId.toString(), originItemId.toString(), amount,
                paymentReference, actor, Timestamp.from(paidAt), comment);
    }

    public List<VoucherSettlementPaymentVO> payments(UUID batchId) {
        return jdbc.query("SELECT p.payment_id, p.operation_id, p.batch_id, p.origin_item_id, p.amount, "
                        + "p.payment_reference, p.paid_by, p.paid_at, p.comment FROM voucher_settlement_payment p "
                        + "JOIN voucher_settlement_item i ON i.origin_item_id = p.origin_item_id "
                        + "WHERE i.batch_id = ? ORDER BY p.paid_at, p.payment_id",
                (rs, row) -> new VoucherSettlementPaymentVO(UUID.fromString(rs.getString("payment_id")),
                        rs.getString("operation_id"), UUID.fromString(rs.getString("batch_id")),
                        UUID.fromString(rs.getString("origin_item_id")), rs.getBigDecimal("amount"),
                        rs.getString("payment_reference"), rs.getString("paid_by"),
                        rs.getTimestamp("paid_at").toInstant(), rs.getString("comment")), batchId.toString());
    }

    public VoucherSettlementPaymentVO paymentByOperation(String operationId) {
        List<VoucherSettlementPaymentVO> rows = jdbc.query("SELECT payment_id, operation_id, batch_id, origin_item_id, "
                        + "amount, payment_reference, paid_by, paid_at, comment FROM voucher_settlement_payment "
                        + "WHERE operation_id = ?",
                (rs, row) -> new VoucherSettlementPaymentVO(UUID.fromString(rs.getString("payment_id")),
                        rs.getString("operation_id"), UUID.fromString(rs.getString("batch_id")),
                        UUID.fromString(rs.getString("origin_item_id")), rs.getBigDecimal("amount"),
                        rs.getString("payment_reference"), rs.getString("paid_by"),
                        rs.getTimestamp("paid_at").toInstant(), rs.getString("comment")), operationId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void refreshStatus(UUID batchId) {
        VoucherSettlementBatchVO batch = batch(batchId);
        BigDecimal paid = new BigDecimal(batch.totalPaidAmount());
        int compared = paid.compareTo(new BigDecimal(batch.totalVoucherAmount()));
        String status = new BigDecimal(batch.totalVoucherAmount()).signum() == 0 ? "READY"
                : compared > 0 ? "OVERPAID" : compared == 0
                ? "PAID" : paid.signum() > 0 ? "PARTIALLY_PAID" : "READY";
        jdbc.update("UPDATE voucher_settlement_batch SET status = ?, update_time = CURRENT_TIMESTAMP(6) "
                + "WHERE batch_id = ?", status, batchId.toString());
    }

    public void audit(String operationId, String requestHash, String actor, String action, String entityType,
            String entityId, String reason) {
        jdbc.update("INSERT INTO clearing_admin_audit (audit_id, operation_id, request_hash, actor_subject, action, "
                        + "entity_type, entity_id, reason, outcome) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'SUCCESS')",
                UUID.randomUUID().toString(), operationId, requestHash, actor, action, entityType, entityId, reason);
    }

    private static VoucherSettlementBatchVO mapBatch(java.sql.ResultSet rs)
            throws java.sql.SQLException {
        String supersedes = rs.getString("supersedes_batch_id");
        return new VoucherSettlementBatchVO(UUID.fromString(rs.getString("batch_id")), rs.getString("operation_id"),
                rs.getDate("business_day").toLocalDate(), rs.getInt("revision"),
                supersedes == null ? null : UUID.fromString(supersedes), rs.getTimestamp("snapshot_at").toInstant(),
                rs.getInt("source_count"), rs.getString("source_sha256"), rs.getInt("merchant_count"),
                rs.getBigDecimal("total_purchase_amount").toPlainString(),
                rs.getBigDecimal("total_voucher_amount").toPlainString(),
                rs.getBigDecimal("total_account_amount").toPlainString(),
                rs.getBigDecimal("total_paid_amount").toPlainString(),
                rs.getString("status"), rs.getString("created_by"), rs.getString("recheck_reason"),
                rs.getTimestamp("create_time").toInstant());
    }

    private static VoucherSettlementItemVO mapItem(java.sql.ResultSet rs) throws java.sql.SQLException {
        BigDecimal voucher = rs.getBigDecimal("voucher_amount");
        BigDecimal paid = rs.getBigDecimal("paid_amount");
        BigDecimal outstanding = voucher.subtract(paid).max(BigDecimal.ZERO);
        String status = paid.signum() <= 0 ? "READY" : paid.compareTo(voucher) > 0 ? "OVERPAID"
                : outstanding.signum() == 0 ? "PAID" : "PARTIALLY_PAID";
        return new VoucherSettlementItemVO(UUID.fromString(rs.getString("item_id")),
                UUID.fromString(rs.getString("origin_item_id")), UUID.fromString(rs.getString("batch_id")),
                rs.getString("merchant_id"), rs.getString("merchant_name"), rs.getString("tenant_id"),
                rs.getString("terminal_id"), rs.getString("window_name"), rs.getInt("redemption_count"),
                rs.getBigDecimal("purchase_amount").toPlainString(), voucher.toPlainString(),
                rs.getBigDecimal("account_amount").toPlainString(), paid.toPlainString(),
                outstanding.toPlainString(), status);
    }

    public record MerchantTerminal(String merchantId, String windowName, String terminalStatus,
            String merchantStatus, String merchantName) {
        public boolean active() {
            return "ACTIVE".equals(terminalStatus) && "ACTIVE".equals(merchantStatus);
        }
    }

    public record Operation(String requestHash, String action, String entityType, String entityId) {
    }

    public record HistoricalTerminal(UUID itemId, UUID originItemId, String merchantId, String windowName,
            String tenantId, String terminalId) {
    }
}
