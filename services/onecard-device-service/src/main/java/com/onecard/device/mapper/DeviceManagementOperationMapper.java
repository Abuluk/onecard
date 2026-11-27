package com.onecard.device.mapper;

import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.entity.DeviceManagementOperation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

@Repository
public class DeviceManagementOperationMapper {

    private final JdbcTemplate jdbc;

    public DeviceManagementOperationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceManagementOperation find(String tenantId, String terminalId, String idempotencyKey) {
        List<DeviceManagementOperation> operations = jdbc.query(
                "SELECT tenant_id, terminal_id, idempotency_key, action, request_digest, result_status, "
                        + "result_certificate_fingerprint, result_update_time FROM device_management_operation "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND idempotency_key = ?",
                (resultSet, rowNumber) -> new DeviceManagementOperation(
                        resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                        resultSet.getString("idempotency_key"), resultSet.getString("action"),
                        resultSet.getString("request_digest"), DeviceStatus.valueOf(resultSet.getString("result_status")),
                        resultSet.getString("result_certificate_fingerprint"),
                        resultSet.getTimestamp("result_update_time").toInstant()),
                tenantId, terminalId, idempotencyKey);
        return operations.isEmpty() ? null : operations.getFirst();
    }

    public void insert(DeviceManagementOperation operation) {
        jdbc.update("INSERT INTO device_management_operation (tenant_id, terminal_id, idempotency_key, action, "
                        + "request_digest, result_status, result_certificate_fingerprint, result_update_time, "
                        + "create_time, update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                operation.tenantId(), operation.terminalId(), operation.idempotencyKey(), operation.action(),
                operation.requestDigest(), operation.resultStatus().name(), operation.resultCertificateFingerprint(),
                Timestamp.from(operation.resultUpdatedAt()), Timestamp.from(operation.resultUpdatedAt()),
                Timestamp.from(operation.resultUpdatedAt()));
    }
}
