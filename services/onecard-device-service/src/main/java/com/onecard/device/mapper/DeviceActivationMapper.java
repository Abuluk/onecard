package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceActivationProofRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceActivationMapper {

    private final JdbcTemplate jdbc;

    public DeviceActivationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceActivationProofRecord findByMessage(String tenantId, String terminalId, UUID messageId) {
        List<DeviceActivationProofRecord> proofs = jdbc.query("SELECT tenant_id, terminal_id, message_id, "
                        + "local_seq_no, body_digest, verified_at FROM device_activation_proof "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?",
                (resultSet, rowNumber) -> new DeviceActivationProofRecord(resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"), UUID.fromString(resultSet.getString("message_id")),
                        resultSet.getLong("local_seq_no"), resultSet.getString("body_digest"),
                        resultSet.getTimestamp("verified_at").toInstant()),
                tenantId, terminalId, messageId.toString());
        return proofs.isEmpty() ? null : proofs.getFirst();
    }

    public void insert(DeviceActivationProofRecord proof) {
        Timestamp verifiedAt = Timestamp.from(proof.verifiedAt());
        jdbc.update("INSERT INTO device_activation_proof (tenant_id, terminal_id, message_id, local_seq_no, "
                        + "body_digest, verified_at, create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                proof.tenantId(), proof.terminalId(), proof.messageId().toString(), proof.localSeqNo(),
                proof.bodyDigest(), verifiedAt, verifiedAt, verifiedAt);
    }
}
