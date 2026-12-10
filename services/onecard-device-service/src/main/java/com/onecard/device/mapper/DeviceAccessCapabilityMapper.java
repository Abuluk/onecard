package com.onecard.device.mapper;

import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.api.dto.ControllerFireInterface;
import com.onecard.device.api.dto.ControllerPowerLossMode;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.entity.DeviceRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Repository
public class DeviceAccessCapabilityMapper {

    private final JdbcTemplate jdbc;

    public DeviceAccessCapabilityMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ControllerAccessCapabilityVO findForActiveAccessDevice(String tenantId, String terminalId) {
        return jdbc.query("SELECT capability.tenant_id, capability.terminal_id, capability.controller_model, "
                        + "capability.firmware_version, capability.protocol, capability.comm_method, "
                        + "capability.reader_protocol, capability.local_capacity, capability.offline_event_capacity, "
                        + "capability.max_offline_cache_ttl_seconds, capability.supported_power_loss_modes, "
                        + "capability.supported_fire_interfaces, capability.master_slave_group_id, "
                        + "capability.controller_link_protection, capability.osdp_secure_channel_cipher, "
                        + "capability.capability_evidence_reference, capability.verification_profile_reference, "
                        + "capability.osdp_secure_channel_supported, capability.osdp_secure_channel_enforced, "
                        + "capability.controller_link_protection_verified, capability.firmware_attested, "
                        + "capability.firmware_consistent_across_master_slave, capability.device_white_listed, "
                        + "capability.national_crypto_credential_chain_verified, capability.verified "
                        + "FROM device_access_capability capability JOIN device_registry registry "
                        + "ON registry.tenant_id = capability.tenant_id AND registry.terminal_id = capability.terminal_id "
                        + "WHERE capability.tenant_id = ? AND capability.terminal_id = ? "
                        + "AND registry.device_type = 'ACCESS' AND registry.status = 'ACTIVE'",
                (resultSet, rowNumber) -> new ControllerAccessCapabilityVO(
                        resultSet.getString("tenant_id"), resultSet.getString("terminal_id"),
                        resultSet.getString("controller_model"), resultSet.getString("firmware_version"),
                        resultSet.getString("protocol"), resultSet.getString("comm_method"),
                        resultSet.getString("reader_protocol"),
                        resultSet.getObject("local_capacity", Integer.class),
                        resultSet.getObject("offline_event_capacity", Integer.class),
                        resultSet.getObject("max_offline_cache_ttl_seconds", Long.class),
                        parseEnumSet(resultSet.getString("supported_power_loss_modes"), ControllerPowerLossMode.class),
                        parseEnumSet(resultSet.getString("supported_fire_interfaces"), ControllerFireInterface.class),
                        resultSet.getString("master_slave_group_id"),
                        resultSet.getString("controller_link_protection"),
                        resultSet.getString("osdp_secure_channel_cipher"),
                        resultSet.getString("capability_evidence_reference"),
                        resultSet.getString("verification_profile_reference"),
                        resultSet.getBoolean("osdp_secure_channel_supported"),
                        resultSet.getBoolean("osdp_secure_channel_enforced"),
                        resultSet.getBoolean("controller_link_protection_verified"),
                        resultSet.getBoolean("firmware_attested"),
                        resultSet.getBoolean("firmware_consistent_across_master_slave"),
                        resultSet.getBoolean("device_white_listed"),
                        resultSet.getBoolean("national_crypto_credential_chain_verified"),
                        resultSet.getBoolean("verified")), tenantId, terminalId)
                .stream().findFirst().orElse(null);
    }

    public DeviceRecord findRegisteredDevice(String tenantId, String terminalId) {
        return jdbc.query("SELECT tenant_id, terminal_id, device_type, protocol, certificate_fingerprint, "
                        + "certificate_serial_number, certificate_not_after, status, create_time, update_time "
                        + "FROM device_registry WHERE tenant_id = ? AND terminal_id = ? FOR UPDATE",
                (resultSet, rowNumber) -> new DeviceRecord(resultSet.getString("tenant_id"),
                        resultSet.getString("terminal_id"), DeviceType.valueOf(resultSet.getString("device_type")),
                        com.onecard.device.api.dto.DeviceProtocol.valueOf(resultSet.getString("protocol")),
                        resultSet.getString("certificate_fingerprint"),
                        resultSet.getString("certificate_serial_number"),
                        resultSet.getTimestamp("certificate_not_after").toInstant(),
                        com.onecard.device.api.dto.DeviceStatus.valueOf(resultSet.getString("status")),
                        resultSet.getTimestamp("create_time").toInstant(),
                        resultSet.getTimestamp("update_time").toInstant()), tenantId, terminalId)
                .stream().findFirst().orElse(null);
    }

    public void lockMasterSlaveGroup(String tenantId, String groupId, Instant lockedAt) {
        try {
            jdbc.update("INSERT INTO device_access_capability_group_lock (tenant_id, master_slave_group_id, "
                            + "create_time, update_time) VALUES (?, ?, ?, ?)",
                    tenantId, groupId, Timestamp.from(lockedAt), Timestamp.from(lockedAt));
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            // The existing group row serializes verified firmware updates.
        }
        jdbc.queryForObject("SELECT master_slave_group_id FROM device_access_capability_group_lock "
                        + "WHERE tenant_id = ? AND master_slave_group_id = ? FOR UPDATE",
                String.class, tenantId, groupId);
    }

    public boolean hasMasterSlaveFirmwareMismatch(String tenantId, String groupId, String terminalId,
            String firmwareVersion) {
        Integer mismatchCount = jdbc.queryForObject("SELECT COUNT(*) FROM device_access_capability "
                        + "WHERE tenant_id = ? AND master_slave_group_id = ? AND terminal_id <> ? "
                        + "AND (firmware_version IS NULL OR firmware_version <> ?)", Integer.class,
                tenantId, groupId, terminalId, firmwareVersion);
        return mismatchCount != null && mismatchCount > 0;
    }

    public void upsert(ControllerAccessCapabilityVO capability, Instant changedAt) {
        int updated = update(capability, changedAt);
        if (updated == 1) return;
        try {
            jdbc.update("INSERT INTO device_access_capability (tenant_id, terminal_id, controller_model, "
                            + "firmware_version, protocol, comm_method, reader_protocol, local_capacity, "
                            + "offline_event_capacity, max_offline_cache_ttl_seconds, supported_power_loss_modes, "
                            + "supported_fire_interfaces, master_slave_group_id, controller_link_protection, "
                            + "osdp_secure_channel_cipher, capability_evidence_reference, "
                            + "verification_profile_reference, osdp_secure_channel_supported, "
                            + "osdp_secure_channel_enforced, controller_link_protection_verified, firmware_attested, "
                            + "firmware_consistent_across_master_slave, device_white_listed, "
                            + "national_crypto_credential_chain_verified, verified, create_time, update_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    capability.tenantId(), capability.deviceId(), capability.controllerModel(),
                    capability.firmwareVersion(), capability.protocol(), capability.commMethod(),
                    capability.readerProtocol(), capability.localCapacity(), capability.offlineEventCapacity(),
                    capability.maxOfflineCacheTtlSeconds(), powerLossModes(capability.supportedPowerLossModes()),
                    fireInterfaces(capability.supportedFireInterfaces()), capability.masterSlaveGroupId(),
                    capability.controllerLinkProtection(), capability.osdpSecureChannelCipher(),
                    capability.capabilityEvidenceReference(), capability.verificationProfileReference(),
                    capability.osdpSecureChannelSupported(), capability.osdpSecureChannelEnforced(),
                    capability.controllerLinkProtectionVerified(), capability.firmwareAttested(),
                    capability.firmwareConsistentAcrossMasterSlave(), capability.deviceWhiteListed(),
                    capability.nationalCryptoCredentialChainVerified(), capability.verified(),
                    Timestamp.from(changedAt), Timestamp.from(changedAt));
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            if (update(capability, changedAt) != 1) throw duplicate;
        }
    }

    private int update(ControllerAccessCapabilityVO capability, Instant changedAt) {
        return jdbc.update("UPDATE device_access_capability SET controller_model = ?, firmware_version = ?, "
                        + "protocol = ?, comm_method = ?, reader_protocol = ?, local_capacity = ?, "
                        + "offline_event_capacity = ?, max_offline_cache_ttl_seconds = ?, "
                        + "supported_power_loss_modes = ?, supported_fire_interfaces = ?, master_slave_group_id = ?, "
                        + "controller_link_protection = ?, osdp_secure_channel_cipher = ?, "
                        + "capability_evidence_reference = ?, verification_profile_reference = ?, "
                        + "osdp_secure_channel_supported = ?, osdp_secure_channel_enforced = ?, "
                        + "controller_link_protection_verified = ?, firmware_attested = ?, "
                        + "firmware_consistent_across_master_slave = ?, device_white_listed = ?, "
                        + "national_crypto_credential_chain_verified = ?, verified = ?, update_time = ? "
                        + "WHERE tenant_id = ? AND terminal_id = ?",
                capability.controllerModel(), capability.firmwareVersion(), capability.protocol(),
                capability.commMethod(), capability.readerProtocol(), capability.localCapacity(),
                capability.offlineEventCapacity(), capability.maxOfflineCacheTtlSeconds(),
                powerLossModes(capability.supportedPowerLossModes()),
                fireInterfaces(capability.supportedFireInterfaces()), capability.masterSlaveGroupId(),
                capability.controllerLinkProtection(), capability.osdpSecureChannelCipher(),
                capability.capabilityEvidenceReference(), capability.verificationProfileReference(),
                capability.osdpSecureChannelSupported(), capability.osdpSecureChannelEnforced(),
                capability.controllerLinkProtectionVerified(), capability.firmwareAttested(),
                capability.firmwareConsistentAcrossMasterSlave(), capability.deviceWhiteListed(),
                capability.nationalCryptoCredentialChainVerified(), capability.verified(), Timestamp.from(changedAt),
                capability.tenantId(), capability.deviceId());
    }

    private static String powerLossModes(Set<ControllerPowerLossMode> values) {
        return values.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }

    private static String fireInterfaces(Set<ControllerFireInterface> values) {
        return values.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }

    private static <T extends Enum<T>> Set<T> parseEnumSet(String value, Class<T> enumType) {
        if (value == null || value.isBlank()) return Set.of();
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .map(item -> Enum.valueOf(enumType, item))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
