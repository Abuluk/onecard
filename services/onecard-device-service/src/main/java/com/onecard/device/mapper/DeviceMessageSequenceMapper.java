package com.onecard.device.mapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

@Repository
public class DeviceMessageSequenceMapper {

    private static final long MAX_SEQUENCE = Long.MAX_VALUE;

    private final JdbcTemplate jdbc;

    public DeviceMessageSequenceMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long lockNextExpected(String tenantId, String terminalId, Instant now) {
        ensureCursor(tenantId, terminalId, now);
        Cursor cursor = findCursorForUpdate(tenantId, terminalId);
        // V7 cursors do not include heartbeat or shadow messages.
        if (cursor.version() != 0) return cursor.nextExpected();

        long expected = findFirstMissing(tenantId, terminalId, 1);
        updateCursor(tenantId, terminalId, expected, now);
        return expected;
    }

    public void reserve(String tenantId, String terminalId, long localSeqNo, String messageId, Instant now) {
        Timestamp timestamp = Timestamp.from(now);
        jdbc.update("INSERT INTO device_message_sequence (tenant_id, terminal_id, local_seq_no, create_time, "
                        + "update_time) VALUES (?, ?, ?, ?, ?)",
                tenantId, terminalId, localSeqNo, timestamp, timestamp);
        jdbc.update("INSERT INTO device_message_identity (tenant_id, terminal_id, message_id, local_seq_no, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, ?, ?)",
                tenantId, terminalId, messageId, localSeqNo, timestamp, timestamp);
    }

    public String messageIdForSequence(String tenantId, String terminalId, long localSeqNo) {
        return jdbc.query("SELECT message_id FROM device_message_identity WHERE tenant_id = ? AND terminal_id = ? "
                        + "AND local_seq_no = ?", (resultSet, rowNumber) -> resultSet.getString(1),
                tenantId, terminalId, localSeqNo).stream().findFirst().orElse(null);
    }

    public Long sequenceForMessage(String tenantId, String terminalId, String messageId) {
        return jdbc.query("SELECT local_seq_no FROM device_message_identity WHERE tenant_id = ? AND terminal_id = ? "
                        + "AND message_id = ?", (resultSet, rowNumber) -> resultSet.getLong(1),
                tenantId, terminalId, messageId).stream().findFirst().orElse(null);
    }

    public long advanceNextExpected(String tenantId, String terminalId, long acceptedLocalSeqNo, Instant now) {
        Cursor cursor = findCursorForUpdate(tenantId, terminalId);
        long expected = cursor.nextExpected();
        if (acceptedLocalSeqNo == expected) expected = findFirstMissing(tenantId, terminalId, expected);
        updateCursor(tenantId, terminalId, expected, now);
        return expected;
    }

    private void ensureCursor(String tenantId, String terminalId, Instant now) {
        Timestamp timestamp = Timestamp.from(now);
        jdbc.update("MERGE INTO device_event_sequence target "
                        + "USING (VALUES (?, ?, ?)) source(tenant_id, terminal_id, changed_at) "
                        + "ON target.tenant_id = source.tenant_id AND target.terminal_id = source.terminal_id "
                        + "WHEN NOT MATCHED THEN INSERT (tenant_id, terminal_id, next_expected_local_seq_no, "
                        + "create_time, update_time) VALUES (source.tenant_id, source.terminal_id, 1, "
                        + "source.changed_at, source.changed_at)", tenantId, terminalId, timestamp);
    }

    private Cursor findCursorForUpdate(String tenantId, String terminalId) {
        return jdbc.queryForObject("SELECT next_expected_local_seq_no, cursor_version FROM device_event_sequence "
                        + "WHERE tenant_id = ? AND terminal_id = ? FOR UPDATE",
                (resultSet, rowNumber) -> new Cursor(resultSet.getLong("next_expected_local_seq_no"),
                        resultSet.getInt("cursor_version")),
                tenantId, terminalId);
    }

    private long findFirstMissing(String tenantId, String terminalId, long startAt) {
        // Candidate successors let the query inspect only the unfilled range after the cursor.
        Long expected = jdbc.queryForObject("SELECT COALESCE(MIN(candidate.local_seq_no), ?) "
                        + "FROM (SELECT CAST(? AS BIGINT) AS local_seq_no UNION ALL "
                        + "SELECT local_seq_no + 1 FROM device_message_sequence "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND local_seq_no >= ? AND local_seq_no < ?) candidate "
                        + "LEFT JOIN device_message_sequence reserved ON reserved.tenant_id = ? "
                        + "AND reserved.terminal_id = ? AND reserved.local_seq_no = candidate.local_seq_no "
                        + "WHERE reserved.local_seq_no IS NULL",
                Long.class, MAX_SEQUENCE, startAt, tenantId, terminalId, startAt, MAX_SEQUENCE, tenantId, terminalId);
        if (expected == null) throw new IllegalStateException("Unable to calculate device message sequence cursor");
        return expected;
    }

    private void updateCursor(String tenantId, String terminalId, long nextExpected, Instant now) {
        jdbc.update("UPDATE device_event_sequence SET next_expected_local_seq_no = ?, cursor_version = 1, "
                        + "update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                nextExpected, Timestamp.from(now), tenantId, terminalId);
    }

    private record Cursor(long nextExpected, int version) {
    }
}
