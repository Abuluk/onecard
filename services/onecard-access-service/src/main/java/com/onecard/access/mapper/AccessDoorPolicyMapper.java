package com.onecard.access.mapper;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorPolicyAuditEvent;
import com.onecard.access.entity.DoorType;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class AccessDoorPolicyMapper {

    private static final String DOOR_ASSET_COLUMNS = "tenant_id, door_id, device_id, door_type, security_zone, "
            + "asset_status, lock_type, fire_interface, anti_passback, interlock_enabled, high_security, "
            + "national_crypto_credential_required, ups_backup_seconds, ups_backup_test_passed, "
            + "approval_evidence_reference, controller_model, firmware_version, protocol, comm_method, "
            + "reader_protocol, local_capacity, offline_event_capacity, offline_cache_ttl_seconds";

    private final JdbcTemplate jdbc;
    private final JsonMapper jsonMapper;

    public AccessDoorPolicyMapper(JdbcTemplate jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
    }

    public boolean saveAsset(DoorAsset asset, Instant changedAt) {
        int updated = jdbc.update("UPDATE access_door_asset SET device_id = ?, door_type = ?, security_zone = ?, "
                        + "asset_status = ?, lock_type = ?, fire_interface = ?, anti_passback = ?, "
                        + "interlock_enabled = ?, high_security = ?, national_crypto_credential_required = ?, "
                        + "ups_backup_seconds = ?, ups_backup_test_passed = ?, approval_evidence_reference = ?, "
                        + "controller_model = ?, firmware_version = ?, protocol = ?, comm_method = ?, "
                        + "reader_protocol = ?, local_capacity = ?, offline_event_capacity = ?, "
                        + "offline_cache_ttl_seconds = ?, "
                        + "update_time = ? WHERE tenant_id = ? AND door_id = ?",
                asset.deviceId(), asset.doorType().name(), asset.securityZone(), asset.status().name(),
                asset.lockType() == null ? null : asset.lockType().name(),
                asset.fireInterface() == null ? null : asset.fireInterface().name(), asset.antiPassback(),
                asset.interlock(), asset.highSecurity(), asset.nationalCryptoCredentialRequired(),
                asset.upsBackupSeconds(), asset.upsBackupTestPassed(), asset.approvalEvidenceReference(),
                asset.controllerModel(), asset.firmwareVersion(), asset.protocol(), asset.commMethod(),
                asset.readerProtocol(), asset.localCapacity(), asset.offlineEventCapacity(),
                asset.offlineCacheTtlSeconds(),
                Timestamp.from(changedAt), asset.tenantId(), asset.doorId());
        if (updated == 1) return false;
        try {
            jdbc.update("INSERT INTO access_door_asset (tenant_id, door_id, device_id, door_type, security_zone, "
                            + "asset_status, lock_type, fire_interface, anti_passback, interlock_enabled, "
                            + "high_security, national_crypto_credential_required, ups_backup_seconds, "
                            + "ups_backup_test_passed, approval_evidence_reference, controller_model, "
                            + "firmware_version, protocol, comm_method, reader_protocol, local_capacity, "
                            + "offline_event_capacity, offline_cache_ttl_seconds, create_time, update_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    asset.tenantId(), asset.doorId(), asset.deviceId(), asset.doorType().name(), asset.securityZone(),
                    asset.status().name(), asset.lockType() == null ? null : asset.lockType().name(),
                    asset.fireInterface() == null ? null : asset.fireInterface().name(), asset.antiPassback(),
                    asset.interlock(), asset.highSecurity(), asset.nationalCryptoCredentialRequired(),
                    asset.upsBackupSeconds(), asset.upsBackupTestPassed(), asset.approvalEvidenceReference(),
                    asset.controllerModel(), asset.firmwareVersion(), asset.protocol(), asset.commMethod(),
                    asset.readerProtocol(), asset.localCapacity(), asset.offlineEventCapacity(),
                    asset.offlineCacheTtlSeconds(),
                    Timestamp.from(changedAt), Timestamp.from(changedAt));
            return true;
        } catch (DuplicateKeyException duplicate) {
            updateAsset(asset, changedAt);
            return false;
        }
    }

    private void updateAsset(DoorAsset asset, Instant changedAt) {
        int updated = jdbc.update("UPDATE access_door_asset SET device_id = ?, door_type = ?, security_zone = ?, "
                        + "asset_status = ?, lock_type = ?, fire_interface = ?, anti_passback = ?, "
                        + "interlock_enabled = ?, high_security = ?, national_crypto_credential_required = ?, "
                        + "ups_backup_seconds = ?, ups_backup_test_passed = ?, approval_evidence_reference = ?, "
                        + "controller_model = ?, firmware_version = ?, protocol = ?, comm_method = ?, "
                        + "reader_protocol = ?, local_capacity = ?, offline_event_capacity = ?, "
                        + "offline_cache_ttl_seconds = ?, "
                        + "update_time = ? WHERE tenant_id = ? AND door_id = ?",
                asset.deviceId(), asset.doorType().name(), asset.securityZone(), asset.status().name(),
                asset.lockType() == null ? null : asset.lockType().name(),
                asset.fireInterface() == null ? null : asset.fireInterface().name(), asset.antiPassback(),
                asset.interlock(), asset.highSecurity(), asset.nationalCryptoCredentialRequired(),
                asset.upsBackupSeconds(), asset.upsBackupTestPassed(), asset.approvalEvidenceReference(),
                asset.controllerModel(), asset.firmwareVersion(), asset.protocol(), asset.commMethod(),
                asset.readerProtocol(), asset.localCapacity(), asset.offlineEventCapacity(),
                asset.offlineCacheTtlSeconds(),
                Timestamp.from(changedAt), asset.tenantId(), asset.doorId());
        if (updated != 1) throw new IllegalStateException("Door asset changed while it was being saved");
    }

    public DoorAsset findAssetForUpdate(String tenantId, String doorId) {
        return jdbc.query("SELECT " + DOOR_ASSET_COLUMNS + " FROM access_door_asset "
                        + "WHERE tenant_id = ? AND door_id = ? FOR UPDATE",
                (resultSet, rowNumber) -> mapAsset(resultSet), tenantId, doorId)
                .stream().findFirst().orElse(null);
    }

    public List<DoorAsset> findApprovedAssetsForScope(String tenantId, String securityZone) {
        return jdbc.query("SELECT " + DOOR_ASSET_COLUMNS + " FROM access_door_asset "
                        + "WHERE tenant_id = ? AND security_zone = ? AND asset_status = 'APPROVED' ORDER BY door_id",
                (resultSet, rowNumber) -> mapAsset(resultSet), tenantId, securityZone).stream()
                .filter(DoorAsset::hasCompleteInventory).toList();
    }

    public List<DoorAsset> findApprovedAssetsForTenant(String tenantId) {
        return jdbc.query("SELECT " + DOOR_ASSET_COLUMNS + " FROM access_door_asset "
                        + "WHERE tenant_id = ? AND asset_status = 'APPROVED' ORDER BY door_id",
                (resultSet, rowNumber) -> mapAsset(resultSet), tenantId);
    }

    public List<DoorAsset> findAssetsForTenant(String tenantId) {
        return jdbc.query("SELECT " + DOOR_ASSET_COLUMNS + " FROM access_door_asset WHERE tenant_id = ? "
                        + "ORDER BY door_id",
                (resultSet, rowNumber) -> mapAsset(resultSet), tenantId);
    }

    public List<DoorAsset> findAssetsForTenant(String tenantId, String search, String status, String deviceId,
            int limit, long offset) {
        StringBuilder sql = new StringBuilder("SELECT " + DOOR_ASSET_COLUMNS
                + " FROM access_door_asset WHERE tenant_id = ?");
        List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(tenantId);
        if (search != null && !search.isBlank()) {
            sql.append(" AND (LOWER(door_id) LIKE ? OR LOWER(security_zone) LIKE ? OR LOWER(device_id) LIKE ? "
                    + "OR LOWER(controller_model) LIKE ?)");
            String searchPattern = "%" + search.trim().toLowerCase(java.util.Locale.ROOT) + "%";
            parameters.add(searchPattern);
            parameters.add(searchPattern);
            parameters.add(searchPattern);
            parameters.add(searchPattern);
        }
        if (status != null) {
            sql.append(" AND asset_status = ?");
            parameters.add(status);
        }
        if (deviceId != null && !deviceId.isBlank()) {
            sql.append(" AND device_id = ?");
            parameters.add(deviceId);
        }
        sql.append(" ORDER BY door_id LIMIT ? OFFSET ?");
        parameters.add(limit);
        parameters.add(offset);
        return jdbc.query(sql.toString(), (resultSet, rowNumber) -> mapAsset(resultSet), parameters.toArray());
    }

    public long countAssetsForTenant(String tenantId, String search, String status, String deviceId) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM access_door_asset WHERE tenant_id = ?");
        List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(tenantId);
        if (search != null && !search.isBlank()) {
            sql.append(" AND (LOWER(door_id) LIKE ? OR LOWER(security_zone) LIKE ? OR LOWER(device_id) LIKE ? "
                    + "OR LOWER(controller_model) LIKE ?)");
            String searchPattern = "%" + search.trim().toLowerCase(java.util.Locale.ROOT) + "%";
            parameters.add(searchPattern);
            parameters.add(searchPattern);
            parameters.add(searchPattern);
            parameters.add(searchPattern);
        }
        if (status != null) {
            sql.append(" AND asset_status = ?");
            parameters.add(status);
        }
        if (deviceId != null && !deviceId.isBlank()) {
            sql.append(" AND device_id = ?");
            parameters.add(deviceId);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    public List<DoorPolicy> findPoliciesForTenant(String tenantId, DoorType doorType, String securityZone,
            int limit, long offset) {
        StringBuilder sql = new StringBuilder("SELECT tenant_id, door_type, security_zone, policy_version, "
                + "policy_status, fire_action, power_loss_behavior, fire_review_approved, fire_approval_reference, "
                + "network_mode, offline_cache_capacity, offline_cache_ttl_seconds, revocation_sla_seconds, "
                + "maximum_offline_window_seconds, expected_offline_events, offline_consumption_cap, "
                + "approved_offline_consumption_ceiling, consumption_cap_evidence_reference, recovery_order_json, "
                + "recovery_order_approved, permission_snapshot_ttl_seconds, credential_snapshot_ttl_seconds, "
                + "consumption_snapshot_ttl_seconds, peak_people, capacity_factor FROM access_door_policy "
                + "WHERE tenant_id = ?");
        java.util.List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(tenantId);
        if (doorType != null) {
            sql.append(" AND door_type = ?");
            parameters.add(doorType.name());
        }
        if (securityZone != null && !securityZone.isBlank()) {
            sql.append(" AND security_zone = ?");
            parameters.add(securityZone);
        }
        sql.append(" ORDER BY update_time DESC, door_type, security_zone, policy_version DESC LIMIT ? OFFSET ?");
        parameters.add(limit);
        parameters.add(offset);
        return jdbc.query(sql.toString(), this::mapPolicy, parameters.toArray());
    }

    public long countPoliciesForTenant(String tenantId, DoorType doorType, String securityZone) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM access_door_policy WHERE tenant_id = ?");
        java.util.List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(tenantId);
        if (doorType != null) {
            sql.append(" AND door_type = ?");
            parameters.add(doorType.name());
        }
        if (securityZone != null && !securityZone.isBlank()) {
            sql.append(" AND security_zone = ?");
            parameters.add(securityZone);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    public boolean hasPublishedPolicy(String tenantId, DoorType doorType, String securityZone) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM access_door_policy WHERE tenant_id = ? "
                        + "AND door_type = ? AND security_zone = ? AND policy_status = 'PUBLISHED'",
                Integer.class, tenantId, doorType.name(), securityZone);
        return count != null && count > 0;
    }

    public Long findCredentialSnapshotTtlSeconds(String tenantId, String securityZone) {
        return jdbc.queryForObject("SELECT MIN(credential_snapshot_ttl_seconds) FROM access_door_policy "
                        + "WHERE tenant_id = ? AND security_zone = ? AND policy_status = 'PUBLISHED'",
                Long.class, tenantId, securityZone);
    }

    public DoorPolicy findCurrentPublishedPolicy(String tenantId, DoorType doorType, String securityZone) {
        return jdbc.query("SELECT tenant_id, door_type, security_zone, policy_version, policy_status, "
                        + "fire_action, power_loss_behavior, "
                        + "fire_review_approved, fire_approval_reference, network_mode, offline_cache_capacity, "
                        + "offline_cache_ttl_seconds, revocation_sla_seconds, maximum_offline_window_seconds, "
                        + "expected_offline_events, offline_consumption_cap, approved_offline_consumption_ceiling, "
                        + "consumption_cap_evidence_reference, recovery_order_json, recovery_order_approved, "
                        + "permission_snapshot_ttl_seconds, credential_snapshot_ttl_seconds, "
                        + "consumption_snapshot_ttl_seconds, peak_people, capacity_factor "
                        + "FROM access_door_policy WHERE tenant_id = ? AND door_type = ? AND security_zone = ? "
                        + "AND policy_status = 'PUBLISHED' ORDER BY policy_version DESC LIMIT 1 FOR UPDATE",
                (resultSet, rowNumber) -> new DoorPolicy(tenantId, doorType, securityZone,
                        resultSet.getLong("policy_version"), DoorPolicy.PolicyStatus.valueOf(
                                resultSet.getString("policy_status")),
                        mapFireReview(resultSet.getString("fire_action"),
                                resultSet.getString("power_loss_behavior"),
                                resultSet.getObject("fire_review_approved", Boolean.class),
                                resultSet.getString("fire_approval_reference")),
                        mapOfflineSettings(resultSet), mapSnapshotTtls(resultSet), mapCapacityPlan(resultSet)),
                tenantId, doorType.name(), securityZone).stream().findFirst().orElse(null);
    }

    public List<DoorAsset> findAssetsForPolicyUpdate(String tenantId, DoorType doorType, String securityZone) {
        return jdbc.query("SELECT " + DOOR_ASSET_COLUMNS + " FROM access_door_asset "
                        + "WHERE tenant_id = ? AND door_type = ? AND security_zone = ? ORDER BY door_id FOR UPDATE",
                (resultSet, rowNumber) -> mapAsset(resultSet), tenantId, doorType.name(), securityZone);
    }

    public long allocateNextPolicyVersion(String tenantId, DoorType doorType, String securityZone,
            Instant changedAt) {
        jdbc.update("MERGE INTO access_door_policy_scope target "
                        + "USING (VALUES (?, ?, ?, ?)) source(tenant_id, door_type, security_zone, changed_at) "
                        + "ON target.tenant_id = source.tenant_id AND target.door_type = source.door_type "
                        + "AND target.security_zone = source.security_zone "
                        + "WHEN NOT MATCHED THEN INSERT (tenant_id, door_type, security_zone, current_version, "
                        + "create_time, update_time) VALUES (source.tenant_id, source.door_type, source.security_zone, "
                        + "0, source.changed_at, source.changed_at)", tenantId, doorType.name(), securityZone,
                Timestamp.from(changedAt));
        Long current = jdbc.queryForObject("SELECT current_version FROM access_door_policy_scope "
                + "WHERE tenant_id = ? AND door_type = ? AND security_zone = ? FOR UPDATE",
                Long.class, tenantId, doorType.name(), securityZone);
        long nextVersion = Math.addExact(current, 1);
        jdbc.update("UPDATE access_door_policy_scope SET current_version = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND door_type = ? AND security_zone = ?",
                nextVersion, Timestamp.from(changedAt), tenantId, doorType.name(), securityZone);
        return nextVersion;
    }

    public PolicyDraftOperation lockPolicyDraftOperation(String tenantId, String idempotencyKey,
            String requestHash, DoorType doorType, String securityZone, Instant changedAt) {
        jdbc.update("MERGE INTO access_door_policy_idempotency target "
                        + "USING (VALUES (?, ?, ?, ?, ?, ?)) source(tenant_id, idempotency_key, request_hash, "
                        + "door_type, security_zone, changed_at) "
                        + "ON target.tenant_id = source.tenant_id AND target.idempotency_key = source.idempotency_key "
                        + "WHEN NOT MATCHED THEN INSERT (tenant_id, idempotency_key, request_hash, door_type, "
                        + "security_zone, policy_version, create_time, update_time) VALUES (source.tenant_id, "
                        + "source.idempotency_key, source.request_hash, source.door_type, source.security_zone, NULL, "
                        + "source.changed_at, source.changed_at)", tenantId, idempotencyKey, requestHash, doorType.name(),
                securityZone, Timestamp.from(changedAt));
        return jdbc.queryForObject("SELECT request_hash, door_type, security_zone, policy_version "
                        + "FROM access_door_policy_idempotency WHERE tenant_id = ? AND idempotency_key = ? FOR UPDATE",
                (resultSet, rowNumber) -> new PolicyDraftOperation(resultSet.getString("request_hash"),
                        DoorType.valueOf(resultSet.getString("door_type")), resultSet.getString("security_zone"),
                        resultSet.getObject("policy_version", Long.class)), tenantId, idempotencyKey);
    }

    public void completePolicyDraftOperation(String tenantId, String idempotencyKey, long policyVersion,
            Instant changedAt) {
        int updated = jdbc.update("UPDATE access_door_policy_idempotency SET policy_version = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND idempotency_key = ? AND policy_version IS NULL",
                policyVersion, Timestamp.from(changedAt), tenantId, idempotencyKey);
        if (updated != 1) throw new IllegalStateException("Door policy idempotency record changed unexpectedly");
    }

    public void insertPolicy(DoorPolicy policy, String recoveryOrderJson, Instant changedAt) {
        jdbc.update("INSERT INTO access_door_policy (tenant_id, door_type, security_zone, policy_version, "
                        + "policy_status, fire_action, power_loss_behavior, fire_review_approved, "
                        + "fire_approval_reference, network_mode, "
                        + "offline_cache_capacity, offline_cache_ttl_seconds, revocation_sla_seconds, "
                        + "maximum_offline_window_seconds, expected_offline_events, offline_consumption_cap, "
                        + "approved_offline_consumption_ceiling, consumption_cap_evidence_reference, "
                        + "recovery_order_json, recovery_order_approved, "
                        + "permission_snapshot_ttl_seconds, credential_snapshot_ttl_seconds, "
                        + "consumption_snapshot_ttl_seconds, peak_people, capacity_factor, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                policy.tenantId(), policy.doorType().name(), policy.securityZone(), policy.policyVersion(),
                policy.status().name(), fireAction(policy), powerLossBehavior(policy), fireReviewApproved(policy),
                fireApprovalReference(policy), networkMode(policy), cacheCapacity(policy), cacheTtl(policy),
                revocationSla(policy), maximumOfflineWindow(policy), expectedOfflineEvents(policy),
                offlineConsumptionCap(policy), approvedOfflineConsumptionCeiling(policy),
                consumptionCapEvidenceReference(policy), recoveryOrderJson, recoveryOrderApproved(policy),
                permissionSnapshotTtl(policy),
                credentialSnapshotTtl(policy),
                consumptionSnapshotTtl(policy), peakPeople(policy), capacityFactor(policy),
                Timestamp.from(changedAt), Timestamp.from(changedAt));
    }

    public DoorPolicy findPolicyForUpdate(String tenantId, DoorType doorType, String securityZone, long version) {
        return jdbc.query("SELECT tenant_id, door_type, security_zone, policy_version, policy_status, "
                        + "fire_action, power_loss_behavior, "
                        + "fire_review_approved, fire_approval_reference, network_mode, offline_cache_capacity, "
                        + "offline_cache_ttl_seconds, revocation_sla_seconds, maximum_offline_window_seconds, "
                        + "expected_offline_events, offline_consumption_cap, approved_offline_consumption_ceiling, "
                        + "consumption_cap_evidence_reference, recovery_order_json, recovery_order_approved, "
                        + "permission_snapshot_ttl_seconds, credential_snapshot_ttl_seconds, "
                        + "consumption_snapshot_ttl_seconds, peak_people, capacity_factor "
                        + "FROM access_door_policy WHERE tenant_id = ? AND door_type = ? AND security_zone = ? "
                        + "AND policy_version = ? FOR UPDATE",
                this::mapPolicy,
                tenantId, doorType.name(), securityZone, version).stream().findFirst().orElse(null);
    }

    private DoorPolicy mapPolicy(java.sql.ResultSet resultSet, int rowNumber) throws java.sql.SQLException {
        return new DoorPolicy(resultSet.getString("tenant_id"), DoorType.valueOf(resultSet.getString("door_type")),
                resultSet.getString("security_zone"), resultSet.getLong("policy_version"),
                DoorPolicy.PolicyStatus.valueOf(resultSet.getString("policy_status")),
                mapFireReview(resultSet.getString("fire_action"), resultSet.getString("power_loss_behavior"),
                        resultSet.getObject("fire_review_approved", Boolean.class),
                        resultSet.getString("fire_approval_reference")),
                mapOfflineSettings(resultSet), mapSnapshotTtls(resultSet), mapCapacityPlan(resultSet));
    }

    private DoorPolicy.FireReview mapFireReview(String fireAction, String powerLossBehavior, Boolean approved,
            String evidenceReference) {
        if (fireAction == null && powerLossBehavior == null && approved == null && evidenceReference == null) {
            return null;
        }
        return new DoorPolicy.FireReview(fireAction == null ? null : DoorPolicy.FireAction.valueOf(fireAction),
                powerLossBehavior == null ? null : DoorPolicy.PowerLossBehavior.valueOf(powerLossBehavior),
                Boolean.TRUE.equals(approved), evidenceReference);
    }

    private DoorPolicy.OfflineSettings mapOfflineSettings(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        if (resultSet.getString("network_mode") == null && resultSet.getObject("offline_cache_capacity") == null
                && resultSet.getObject("offline_cache_ttl_seconds") == null
                && resultSet.getObject("revocation_sla_seconds") == null
                && resultSet.getObject("maximum_offline_window_seconds") == null
                && resultSet.getObject("expected_offline_events") == null
                && resultSet.getBigDecimal("offline_consumption_cap") == null
                && resultSet.getBigDecimal("approved_offline_consumption_ceiling") == null
                && resultSet.getString("consumption_cap_evidence_reference") == null
                && resultSet.getString("recovery_order_json") == null
                && resultSet.getObject("recovery_order_approved") == null) {
            return null;
        }
        String networkMode = resultSet.getString("network_mode");
        return new DoorPolicy.OfflineSettings(networkMode == null ? null : DoorPolicy.NetworkMode.valueOf(networkMode),
                                resultSet.getObject("offline_cache_capacity", Integer.class),
                                resultSet.getObject("offline_cache_ttl_seconds", Long.class),
                                resultSet.getObject("revocation_sla_seconds", Long.class),
                                resultSet.getObject("maximum_offline_window_seconds", Long.class),
                                resultSet.getObject("expected_offline_events", Integer.class),
                                resultSet.getBigDecimal("offline_consumption_cap"),
                                resultSet.getBigDecimal("approved_offline_consumption_ceiling"),
                                parseRecoveryOrder(resultSet.getString("recovery_order_json")),
                                Boolean.TRUE.equals(resultSet.getObject("recovery_order_approved", Boolean.class)),
                                resultSet.getString("consumption_cap_evidence_reference"));
    }

    private static DoorPolicy.SnapshotTtls mapSnapshotTtls(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        Long permissionTtl = resultSet.getObject("permission_snapshot_ttl_seconds", Long.class);
        Long credentialTtl = resultSet.getObject("credential_snapshot_ttl_seconds", Long.class);
        Long consumptionTtl = resultSet.getObject("consumption_snapshot_ttl_seconds", Long.class);
        if (permissionTtl == null && credentialTtl == null && consumptionTtl == null) return null;
        return new DoorPolicy.SnapshotTtls(permissionTtl, credentialTtl, consumptionTtl);
    }

    private static DoorPolicy.CapacityPlan mapCapacityPlan(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        Integer peakPeople = resultSet.getObject("peak_people", Integer.class);
        java.math.BigDecimal capacityFactor = resultSet.getBigDecimal("capacity_factor");
        if (peakPeople == null && capacityFactor == null) return null;
        return new DoorPolicy.CapacityPlan(peakPeople, capacityFactor);
    }

    private static String fireAction(DoorPolicy policy) {
        return policy.fireReview() == null || policy.fireReview().fireAction() == null
                ? null : policy.fireReview().fireAction().name();
    }

    private static String powerLossBehavior(DoorPolicy policy) {
        return policy.fireReview() == null || policy.fireReview().powerLossBehavior() == null
                ? null : policy.fireReview().powerLossBehavior().name();
    }

    private static Boolean fireReviewApproved(DoorPolicy policy) {
        return policy.fireReview() == null ? null : policy.fireReview().approved();
    }

    private static String fireApprovalReference(DoorPolicy policy) {
        return policy.fireReview() == null ? null : policy.fireReview().evidenceReference();
    }

    private static String networkMode(DoorPolicy policy) {
        return policy.offlineSettings() == null || policy.offlineSettings().networkMode() == null
                ? null : policy.offlineSettings().networkMode().name();
    }

    private static Integer cacheCapacity(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().cacheCapacity();
    }

    private static Long cacheTtl(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().cacheTtlSeconds();
    }

    private static Long revocationSla(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().revocationSlaSeconds();
    }

    private static Long maximumOfflineWindow(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().maximumOfflineWindowSeconds();
    }

    private static Integer expectedOfflineEvents(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().expectedOfflineEvents();
    }

    private static java.math.BigDecimal offlineConsumptionCap(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().offlineConsumptionCap();
    }

    private static java.math.BigDecimal approvedOfflineConsumptionCeiling(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().approvedOfflineConsumptionCeiling();
    }

    private static String consumptionCapEvidenceReference(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().consumptionCapEvidenceReference();
    }

    private static Boolean recoveryOrderApproved(DoorPolicy policy) {
        return policy.offlineSettings() == null ? null : policy.offlineSettings().recoveryOrderApproved();
    }

    private static Long permissionSnapshotTtl(DoorPolicy policy) {
        return policy.snapshotTtls() == null ? null : policy.snapshotTtls().permissionSeconds();
    }

    private static Long credentialSnapshotTtl(DoorPolicy policy) {
        return policy.snapshotTtls() == null ? null : policy.snapshotTtls().credentialSeconds();
    }

    private static Long consumptionSnapshotTtl(DoorPolicy policy) {
        return policy.snapshotTtls() == null ? null : policy.snapshotTtls().consumptionSeconds();
    }

    private static Integer peakPeople(DoorPolicy policy) {
        return policy.capacityPlan() == null ? null : policy.capacityPlan().peakPeople();
    }

    private static java.math.BigDecimal capacityFactor(DoorPolicy policy) {
        return policy.capacityPlan() == null ? null : policy.capacityPlan().capacityFactor();
    }

    private List<DoorPolicy.RecoveryStep> parseRecoveryOrder(String recoveryOrderJson) {
        if (recoveryOrderJson == null) return null;
        try {
            var recoveryOrder = jsonMapper.readTree(recoveryOrderJson);
            if (!recoveryOrder.isArray()) {
                throw new IllegalArgumentException("Recovery order must be a JSON array");
            }
            return java.util.stream.StreamSupport.stream(recoveryOrder.spliterator(), false)
                    .map(step -> DoorPolicy.RecoveryStep.valueOf(step.asString()))
                    .toList();
        } catch (Exception exception) {
            throw new IllegalStateException("Stored door policy recovery order is invalid", exception);
        }
    }

    public int transitionPolicy(String tenantId, DoorType doorType, String securityZone, long version,
            DoorPolicy.PolicyStatus expectedStatus, DoorPolicy.PolicyStatus nextStatus, Instant changedAt) {
        return jdbc.update("UPDATE access_door_policy SET policy_status = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND door_type = ? AND security_zone = ? "
                        + "AND policy_version = ? AND policy_status = ?",
                nextStatus.name(), Timestamp.from(changedAt), tenantId, doorType.name(), securityZone, version,
                expectedStatus.name());
    }

    public AuditHead lockAuditHead(String tenantId, DoorType doorType, String securityZone, Instant changedAt) {
        jdbc.update("MERGE INTO access_door_policy_audit_head target "
                        + "USING (VALUES (?, ?, ?, ?)) source(tenant_id, door_type, security_zone, changed_at) "
                        + "ON target.tenant_id = source.tenant_id AND target.door_type = source.door_type "
                        + "AND target.security_zone = source.security_zone "
                        + "WHEN NOT MATCHED THEN INSERT (tenant_id, door_type, security_zone, current_sequence, "
                        + "create_time, update_time) VALUES (source.tenant_id, source.door_type, source.security_zone, "
                        + "0, source.changed_at, source.changed_at)", tenantId, doorType.name(), securityZone,
                Timestamp.from(changedAt));
        return jdbc.queryForObject("SELECT current_sequence, current_hash FROM access_door_policy_audit_head "
                        + "WHERE tenant_id = ? AND door_type = ? AND security_zone = ? FOR UPDATE",
                (resultSet, rowNumber) -> new AuditHead(resultSet.getLong("current_sequence"),
                        resultSet.getString("current_hash")),
                tenantId, doorType.name(), securityZone);
    }

    public void appendAuditEvent(DoorPolicyAuditEvent event) {
        jdbc.update("INSERT INTO access_door_policy_audit_event (event_id, tenant_id, door_type, security_zone, "
                        + "event_sequence, policy_version, event_type, actor_id, occurred_at, payload_hash, "
                        + "previous_hash, event_hash, event_payload, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                event.eventId().toString(), event.tenantId(), event.doorType().name(), event.securityZone(),
                event.eventSequence(), event.policyVersion(), event.eventType(), event.actorId(),
                Timestamp.from(event.occurredAt()), event.payloadHash(), event.previousHash(), event.eventHash(),
                event.eventPayload(), Timestamp.from(event.occurredAt()), Timestamp.from(event.occurredAt()));
        jdbc.update("INSERT INTO access_door_policy_audit_delivery (event_id, create_time, update_time) "
                        + "VALUES (?, ?, ?)", event.eventId().toString(), Timestamp.from(event.occurredAt()),
                Timestamp.from(event.occurredAt()));
        jdbc.update("UPDATE access_door_policy_audit_head SET current_sequence = ?, current_hash = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND door_type = ? AND security_zone = ?",
                event.eventSequence(), event.eventHash(), Timestamp.from(event.occurredAt()), event.tenantId(),
                event.doorType().name(), event.securityZone());
    }

    public int countAuditEvents(String tenantId, DoorType doorType, String securityZone) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM access_door_policy_audit_event "
                + "WHERE tenant_id = ? AND door_type = ? AND security_zone = ?", Integer.class,
                tenantId, doorType.name(), securityZone);
    }

    public List<DoorPolicyAuditEvent> findPolicyAuditEvents(String tenantId, int limit, long offset) {
        return jdbc.query("SELECT event_id, tenant_id, door_type, security_zone, event_sequence, policy_version, "
                        + "event_type, actor_id, occurred_at, payload_hash, previous_hash, event_hash, event_payload "
                        + "FROM access_door_policy_audit_event WHERE tenant_id = ? "
                        + "ORDER BY occurred_at DESC, event_sequence DESC, event_id ASC LIMIT ? OFFSET ?",
                (resultSet, rowNumber) -> new DoorPolicyAuditEvent(
                        UUID.fromString(resultSet.getString("event_id")), resultSet.getString("tenant_id"),
                        DoorType.valueOf(resultSet.getString("door_type")), resultSet.getString("security_zone"),
                        resultSet.getLong("event_sequence"), resultSet.getLong("policy_version"),
                        resultSet.getString("event_type"), resultSet.getString("actor_id"),
                        resultSet.getTimestamp("occurred_at").toInstant(), resultSet.getString("payload_hash"),
                        resultSet.getString("previous_hash"), resultSet.getString("event_hash"),
                        resultSet.getString("event_payload")), tenantId, limit, offset);
    }

    public long countPolicyAuditEvents(String tenantId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM access_door_policy_audit_event WHERE tenant_id = ?",
                Long.class, tenantId);
        return count == null ? 0 : count;
    }

    private static DoorAsset mapAsset(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        return new DoorAsset(resultSet.getString("tenant_id"), resultSet.getString("door_id"),
                resultSet.getString("device_id"), DoorType.valueOf(resultSet.getString("door_type")),
                resultSet.getString("security_zone"),
                DoorAsset.AssetStatus.valueOf(resultSet.getString("asset_status")),
                enumValue(resultSet.getString("lock_type"), DoorAsset.LockType.class),
                enumValue(resultSet.getString("fire_interface"), DoorAsset.FireInterface.class),
                resultSet.getObject("anti_passback", Boolean.class),
                resultSet.getObject("interlock_enabled", Boolean.class),
                resultSet.getObject("high_security", Boolean.class),
                resultSet.getObject("national_crypto_credential_required", Boolean.class),
                resultSet.getObject("ups_backup_seconds", Long.class),
                resultSet.getObject("ups_backup_test_passed", Boolean.class),
                resultSet.getString("approval_evidence_reference"), resultSet.getString("controller_model"),
                resultSet.getString("firmware_version"), resultSet.getString("protocol"),
                resultSet.getString("comm_method"), resultSet.getString("reader_protocol"),
                resultSet.getObject("local_capacity", Integer.class),
                resultSet.getObject("offline_event_capacity", Integer.class),
                resultSet.getObject("offline_cache_ttl_seconds", Long.class));
    }

    private static <T extends Enum<T>> T enumValue(String value, Class<T> type) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    public record AuditHead(long sequence, String hash) {
    }

    public record PolicyDraftOperation(String requestHash, DoorType doorType, String securityZone,
            Long policyVersion) {
    }
}
