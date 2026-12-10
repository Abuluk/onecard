package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.dto.ControllerAccessCapabilityDTO;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceAccessCapabilityMapper;
import jakarta.validation.Validator;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class DeviceAccessCapabilityService {

    private final DeviceAccessCapabilityMapper mapper;
    private final DeviceAuditMapper auditMapper;
    private final Validator validator;

    public DeviceAccessCapabilityService(DeviceAccessCapabilityMapper mapper, DeviceAuditMapper auditMapper,
            Validator validator) {
        this.mapper = mapper;
        this.auditMapper = auditMapper;
        this.validator = validator;
    }

    @Transactional(readOnly = true)
    public ControllerAccessCapabilityVO get(String tenantId, String terminalId) {
        ControllerAccessCapabilityVO capability = mapper.findForActiveAccessDevice(tenantId, terminalId);
        if (capability == null) {
            throw new BizException("NOT_FOUND", "Active access device capability was not found");
        }
        return capability;
    }

    @Transactional
    public ControllerAccessCapabilityVO record(String tenantId, String terminalId,
            ControllerAccessCapabilityDTO request, String actorClientId) {
        if (request == null || actorClientId == null || actorClientId.isBlank()) {
            throw new BizException("VALIDATION_ERROR", "A capability declaration and assessor identity are required");
        }
        var requestViolations = validator.validate(request);
        if (!requestViolations.isEmpty()) {
            throw new BizException("VALIDATION_ERROR", "Controller capability declaration is invalid");
        }
        var device = mapper.findRegisteredDevice(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        if (device.deviceType() != DeviceType.ACCESS || device.status() == DeviceStatus.REVOKED) {
            throw new BizException("DEVICE_STATE_CONFLICT", "Capability can only be recorded for a non-revoked access device");
        }
        ControllerAccessCapabilityVO capability = new ControllerAccessCapabilityVO(tenantId, terminalId,
                request.controllerModel(), request.firmwareVersion(), request.protocol(), request.commMethod(),
                request.readerProtocol(), request.localCapacity(), request.offlineEventCapacity(),
                request.maxOfflineCacheTtlSeconds(), request.supportedPowerLossModes(),
                request.supportedFireInterfaces(), request.masterSlaveGroupId(), request.controllerLinkProtection(),
                request.osdpSecureChannelCipher(), request.capabilityEvidenceReference(),
                request.verificationProfileReference(), Boolean.TRUE.equals(request.osdpSecureChannelSupported()),
                Boolean.TRUE.equals(request.osdpSecureChannelEnforced()),
                Boolean.TRUE.equals(request.controllerLinkProtectionVerified()),
                Boolean.TRUE.equals(request.firmwareAttested()),
                Boolean.TRUE.equals(request.firmwareConsistentAcrossMasterSlave()),
                Boolean.TRUE.equals(request.deviceWhiteListed()),
                Boolean.TRUE.equals(request.nationalCryptoCredentialChainVerified()),
                Boolean.TRUE.equals(request.verified()));
        if (!validator.validate(capability).isEmpty()) {
            throw new BizException("VALIDATION_ERROR", "Controller capability evidence is incomplete or inconsistent");
        }

        Instant recordedAt = Instant.now();
        if (capability.verified() && capability.masterSlaveGroupId() != null
                && !capability.masterSlaveGroupId().isBlank()) {
            mapper.lockMasterSlaveGroup(tenantId, capability.masterSlaveGroupId(), recordedAt);
            if (mapper.hasMasterSlaveFirmwareMismatch(tenantId, capability.masterSlaveGroupId(), terminalId,
                    capability.firmwareVersion())) {
                throw new BizException("DEVICE_STATE_CONFLICT",
                        "Verified controllers in one master-slave group must use the same firmware version");
            }
        }
        mapper.upsert(capability, recordedAt);
        String outcome = capability.verified() ? "VERIFIED" : "DECLARED";
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_ACCESS_CAPABILITY_RECORDED", outcome,
                MDC.get("traceId"), "{\"verified\":" + capability.verified() + "}");
        return capability;
    }
}
