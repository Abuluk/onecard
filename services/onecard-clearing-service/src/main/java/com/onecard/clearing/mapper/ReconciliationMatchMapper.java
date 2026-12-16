package com.onecard.clearing.mapper;

import com.onecard.clearing.entity.ReconciliationMatch;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationMatchMapper {
    private final JdbcTemplate jdbc;

    public ReconciliationMatchMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertAll(UUID importId, List<ReconciliationMatch> matches, Instant now) {
        jdbc.batchUpdate("INSERT INTO reconciliation_match (match_id, import_id, record_index, source_row_number, "
                        + "business_type, merchant_order_no, provider_trade_no, refund_request_no, provider_amount, "
                        + "service_fee, match_status, difference_code, payment_id, refund_id, account_operation_id, "
                        + "create_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                matches, 250, (PreparedStatement statement, ReconciliationMatch match) -> {
                    statement.setString(1, UUID.randomUUID().toString());
                    statement.setString(2, importId.toString());
                    statement.setInt(3, match.recordIndex());
                    if (match.sourceRowNumber() == null) statement.setNull(4, java.sql.Types.INTEGER);
                    else statement.setInt(4, match.sourceRowNumber());
                    statement.setString(5, match.businessType());
                    statement.setString(6, match.merchantOrderNo());
                    statement.setString(7, match.providerTradeNo());
                    statement.setString(8, match.refundRequestNo());
                    statement.setBigDecimal(9, match.providerAmount());
                    statement.setBigDecimal(10, match.serviceFee());
                    statement.setString(11, match.matchStatus());
                    statement.setString(12, match.differenceCode());
                    statement.setString(13, match.paymentId() == null ? null : match.paymentId().toString());
                    statement.setString(14, match.refundId() == null ? null : match.refundId().toString());
                    statement.setString(15, match.accountOperationId());
                    statement.setTimestamp(16, Timestamp.from(now));
                });
    }

    public List<ReconciliationMatch> findByImport(UUID importId) {
        return jdbc.query("SELECT record_index, source_row_number, business_type, merchant_order_no, "
                        + "provider_trade_no, refund_request_no, provider_amount, service_fee, match_status, "
                        + "difference_code, payment_id, refund_id, account_operation_id "
                        + "FROM reconciliation_match WHERE import_id = ? "
                        + "ORDER BY record_index", (rs, row) -> new ReconciliationMatch(rs.getInt("record_index"),
                        (Integer) rs.getObject("source_row_number"), rs.getString("business_type"),
                        rs.getString("merchant_order_no"), rs.getString("provider_trade_no"),
                        rs.getString("refund_request_no"), rs.getBigDecimal("provider_amount"),
                        rs.getBigDecimal("service_fee"), rs.getString("match_status"), rs.getString("difference_code"),
                        rs.getString("payment_id") == null ? null : UUID.fromString(rs.getString("payment_id")),
                        rs.getString("refund_id") == null ? null : UUID.fromString(rs.getString("refund_id")),
                        rs.getString("account_operation_id")),
                importId.toString());
    }
}
