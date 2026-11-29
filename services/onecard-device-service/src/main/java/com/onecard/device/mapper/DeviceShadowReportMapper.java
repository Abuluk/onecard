package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceShadowReportRecord;
import com.onecard.device.vo.DeviceShadowReportReceiptStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceShadowReportMapper {

    private static final String COLUMNS = "tenant_id, terminal_id, message_id, local_seq_no, reported_version, "
            + "reported_state_json, reported_digest, receipt_status, received_at";

    private final JdbcTemplate jdbc;

    public DeviceShadowReportMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceShadowReportRecord findByMessage(String tenantId, String terminalId, UUID messageId) {
        return find("SELECT " + COLUMNS + " FROM device_shadow_report "
                + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                tenantId, terminalId, messageId.toString());
    }

    public DeviceShadowReportRecord findBySequence(String tenantId, String terminalId, long localSeqNo) {
        return find("SELECT " + COLUMNS + " FROM device_shadow_report "
                + "WHERE tenant_id = ? AND terminal_id = ? AND local_seq_no = ?",
                tenantId, terminalId, localSeqNo);
    }

    public void insert(DeviceShadowReportRecord report) {
        jdbc.update("INSERT INTO device_shadow_report (tenant_id, terminal_id, message_id, local_seq_no, "
                        + "reported_version, reported_state_json, reported_digest, receipt_status, received_at, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                report.tenantId(), report.terminalId(), report.messageId().toString(), report.localSeqNo(),
                report.reportedVersion(), report.reportedStateJson(), report.reportedDigest(),
                report.receiptStatus().name(), Timestamp.from(report.receivedAt()),
                Timestamp.from(report.receivedAt()), Timestamp.from(report.receivedAt()));
    }

    public boolean tryInsert(DeviceShadowReportRecord report) {
        try {
            insert(report);
            return true;
        } catch (DuplicateKeyException ignored) {
            return false;
        }
    }

    private DeviceShadowReportRecord find(String sql, Object... args) {
        List<DeviceShadowReportRecord> reports = jdbc.query(sql, (resultSet, rowNumber) ->
                new DeviceShadowReportRecord(resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"), UUID.fromString(resultSet.getString("message_id")),
                        resultSet.getLong("local_seq_no"), resultSet.getLong("reported_version"),
                        resultSet.getString("reported_state_json"), resultSet.getString("reported_digest"),
                        DeviceShadowReportReceiptStatus.valueOf(resultSet.getString("receipt_status")),
                        resultSet.getTimestamp("received_at").toInstant()), args);
        return reports.isEmpty() ? null : reports.getFirst();
    }
}
