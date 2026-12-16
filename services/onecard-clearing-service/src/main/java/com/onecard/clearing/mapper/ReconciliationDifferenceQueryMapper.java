package com.onecard.clearing.mapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationDifferenceQueryMapper {
    private final JdbcTemplate jdbc;

    public ReconciliationDifferenceQueryMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DifferencePage findPage(UUID importId, UUID afterDifferenceId, String afterRecordType, int limit) {
        String cursor = afterDifferenceId == null ? "" : "AND (difference_id > ? "
                + "OR (difference_id = ? AND record_type > ?)) ";
        List<Object> parameters = new ArrayList<>();
        parameters.add(importId.toString());
        parameters.add(importId.toString());
        parameters.add(importId.toString());
        if (afterDifferenceId != null) {
            parameters.add(afterDifferenceId.toString());
            parameters.add(afterDifferenceId.toString());
            parameters.add(afterRecordType);
        }
        parameters.add(limit + 1);
        String sql = "SELECT difference_id, record_type, operation_id, source_row_number, business_type, "
                + "merchant_order_no, provider_trade_no, refund_request_no, provider_amount, service_fee, "
                + "payment_id, refund_id, account_id, source_journal_id, account_journal_id, source_amount, "
                + "account_amount, currency, difference_code, tenant_id, terminal_id, local_sequence, message_id "
                + "FROM (SELECT " + sourceColumns() + " FROM reconciliation_source_difference "
                + "WHERE import_id = ? UNION ALL "
                + "SELECT " + matchColumns() + " FROM reconciliation_match WHERE import_id = ? "
                + "AND match_status <> 'MATCHED' AND difference_code IS NOT NULL) differences "
                + "WHERE import_id = ? " + cursor + "ORDER BY difference_id, record_type LIMIT ?";
        List<DifferenceRow> rows = jdbc.query(sql, (rs, row) -> new DifferenceRow(
                UUID.fromString(rs.getString("difference_id")), rs.getString("record_type"),
                rs.getString("operation_id"), (Integer) rs.getObject("source_row_number"),
                rs.getString("business_type"), rs.getString("merchant_order_no"), rs.getString("provider_trade_no"),
                rs.getString("refund_request_no"), rs.getBigDecimal("provider_amount"), rs.getBigDecimal("service_fee"),
                uuid(rs.getString("payment_id")), uuid(rs.getString("refund_id")), uuid(rs.getString("account_id")),
                uuid(rs.getString("source_journal_id")), uuid(rs.getString("account_journal_id")),
                rs.getBigDecimal("source_amount"), rs.getBigDecimal("account_amount"), rs.getString("currency"),
                rs.getString("difference_code"), rs.getString("tenant_id"), rs.getString("terminal_id"),
                number(rs.getObject("local_sequence")), uuid(rs.getString("message_id"))), parameters.toArray());
        boolean hasMore = rows.size() > limit;
        List<DifferenceRow> items = hasMore ? List.copyOf(rows.subList(0, limit)) : rows;
        UUID nextDifferenceId = hasMore ? items.getLast().differenceId() : null;
        String nextRecordType = hasMore ? items.getLast().recordType() : null;
        return new DifferencePage(items, nextDifferenceId, nextRecordType, hasMore);
    }

    private static String matchColumns() {
        return "match_id AS difference_id, import_id, 'PROVIDER_BILL' AS record_type, account_operation_id AS operation_id, "
                + "source_row_number, business_type, merchant_order_no, provider_trade_no, refund_request_no, "
                + "provider_amount, service_fee, payment_id, refund_id, CAST(NULL AS CHAR(36)) AS account_id, "
                + "CAST(NULL AS CHAR(36)) AS source_journal_id, CAST(NULL AS CHAR(36)) AS account_journal_id, "
                + "CAST(NULL AS DECIMAL(19, 2)) AS source_amount, CAST(NULL AS DECIMAL(19, 2)) AS account_amount, "
                + "CAST(NULL AS CHAR(3)) AS currency, difference_code, CAST(NULL AS CHAR(64)) AS tenant_id, "
                + "CAST(NULL AS CHAR(64)) AS terminal_id, CAST(NULL AS BIGINT) AS local_sequence, "
                + "CAST(NULL AS CHAR(36)) AS message_id";
    }

    private static String sourceColumns() {
        return "difference_id, import_id, record_type, operation_id, CAST(NULL AS INTEGER) AS source_row_number, "
                + "CAST(NULL AS CHAR(32)) AS business_type, CAST(NULL AS CHAR(128)) AS merchant_order_no, "
                + "CAST(NULL AS CHAR(128)) AS provider_trade_no, CAST(NULL AS CHAR(64)) AS refund_request_no, "
                + "CAST(NULL AS DECIMAL(19, 2)) AS provider_amount, CAST(NULL AS DECIMAL(19, 2)) AS service_fee, "
                + "CAST(NULL AS CHAR(36)) AS payment_id, CAST(NULL AS CHAR(36)) AS refund_id, account_id, "
                + "source_journal_id, account_journal_id, source_amount, account_amount, currency, difference_code, "
                + "tenant_id, terminal_id, local_sequence, message_id";
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    private static Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    public record DifferencePage(List<DifferenceRow> items, UUID nextDifferenceId,
            String nextRecordType, boolean hasMore) {
        public DifferencePage {
            items = List.copyOf(items);
        }
    }

    public record DifferenceRow(UUID differenceId, String recordType, String operationId,
            Integer sourceRowNumber, String businessType, String merchantOrderNo, String providerTradeNo,
            String refundRequestNo, BigDecimal providerAmount, BigDecimal serviceFee, UUID paymentId, UUID refundId,
            UUID accountId, UUID sourceJournalId, UUID accountJournalId, BigDecimal sourceAmount,
            BigDecimal accountAmount, String currency, String differenceCode, String tenantId,
            String terminalId, Long localSequence, UUID messageId) {
    }
}
