package com.onecard.device.mapper;

import com.onecard.common.exception.BizException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class DeviceOnlineDebitIntentMapper {

    private final JdbcTemplate jdbc;

    public DeviceOnlineDebitIntentMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void reserve(String tenantId, String terminalId, String messageId, long localSeqNo,
            String payloadDigest, String operationId, UUID reservationId, Long tokenVersion, Instant now) {
        try {
            jdbc.update("INSERT INTO device_online_debit_intent (tenant_id, terminal_id, message_id, local_seq_no, "
                            + "payload_digest, operation_id, reservation_id, token_version, create_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    tenantId, terminalId, messageId, localSeqNo, payloadDigest, operationId,
                    reservationId == null ? null : reservationId.toString(), tokenVersion, Timestamp.from(now));
        } catch (DuplicateKeyException duplicate) {
            Intent existing = find(tenantId, terminalId, messageId);
            if (existing == null || existing.localSeqNo() != localSeqNo
                    || !existing.payloadDigest().equals(payloadDigest)
                    || !existing.operationId().equals(operationId)
                    || !Objects.equals(existing.reservationId(), reservationId)
                    || !Objects.equals(existing.tokenVersion(), tokenVersion)) {
                throw new BizException("DEVICE_EVENT_CONFLICT", "Online debit identity conflicts with a stored message");
            }
        }
    }

    public Intent find(String tenantId, String terminalId, String messageId) {
        List<Intent> rows = jdbc.query("SELECT local_seq_no, payload_digest, operation_id, reservation_id, token_version "
                        + "FROM device_online_debit_intent WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                (resultSet, rowNumber) -> {
                    long tokenVersion = resultSet.getLong(5);
                    Long nullableTokenVersion = resultSet.wasNull() ? null : tokenVersion;
                    return new Intent(resultSet.getLong(1), resultSet.getString(2), resultSet.getString(3),
                            resultSet.getString(4) == null ? null : UUID.fromString(resultSet.getString(4)),
                            nullableTokenVersion);
                },
                tenantId, terminalId, messageId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public record Intent(long localSeqNo, String payloadDigest, String operationId, UUID reservationId,
            Long tokenVersion) {
    }
}
