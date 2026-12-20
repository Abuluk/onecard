package com.onecard.device.mapper;

import com.onecard.device.entity.DeviceOfflinePolicyRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class DeviceOfflinePolicyMapper {

    private static final String COLUMNS = "tenant_id, terminal_id, account_id, card_id, reservation_id, "
            + "policy_version, max_transaction_amount, freeze_entries_json";

    private final JdbcTemplate jdbc;

    public DeviceOfflinePolicyMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeviceOfflinePolicyRecord find(String tenantId, String terminalId, UUID cardId, boolean lock) {
        List<DeviceOfflinePolicyRecord> rows = jdbc.query("SELECT " + COLUMNS + " FROM device_offline_policy "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND card_id = ?" + (lock ? " FOR UPDATE" : ""),
                (resultSet, rowNumber) -> new DeviceOfflinePolicyRecord(resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"), UUID.fromString(resultSet.getString("account_id")),
                        UUID.fromString(resultSet.getString("card_id")),
                        UUID.fromString(resultSet.getString("reservation_id")), resultSet.getLong("policy_version"),
                        resultSet.getBigDecimal("max_transaction_amount"), resultSet.getString("freeze_entries_json")),
                tenantId, terminalId, cardId.toString());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void insert(DeviceOfflinePolicyRecord policy, Instant now) {
        Timestamp timestamp = Timestamp.from(now);
        jdbc.update("INSERT INTO device_offline_policy (tenant_id, terminal_id, account_id, card_id, reservation_id, "
                        + "policy_version, max_transaction_amount, freeze_entries_json, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                policy.tenantId(), policy.terminalId(), policy.accountId().toString(), policy.cardId().toString(),
                policy.reservationId().toString(), policy.policyVersion(), policy.maxTransactionAmount(),
                policy.freezeEntriesJson(), timestamp, timestamp);
    }

    public void update(DeviceOfflinePolicyRecord policy, Instant now) {
        jdbc.update("UPDATE device_offline_policy SET account_id = ?, reservation_id = ?, policy_version = ?, "
                        + "max_transaction_amount = ?, freeze_entries_json = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ? AND card_id = ?",
                policy.accountId().toString(), policy.reservationId().toString(), policy.policyVersion(),
                policy.maxTransactionAmount(), policy.freezeEntriesJson(), Timestamp.from(now), policy.tenantId(),
                policy.terminalId(), policy.cardId().toString());
    }
}
