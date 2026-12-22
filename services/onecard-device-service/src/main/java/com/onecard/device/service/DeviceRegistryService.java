package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceRegistryVO;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.dto.RegisterDeviceDTO;
import com.onecard.device.dto.DeviceRegistryQuery;
import com.onecard.device.dto.DeviceLifecycleDTO;
import com.onecard.device.dto.RotateDeviceCertificateDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceManagementOperation;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceManagementOperationMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.vo.DeviceManagementVO;
import com.onecard.device.vo.DeviceRegistryPageVO;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.List;

@Service
public class DeviceRegistryService {

    private final DeviceRegistryMapper registryMapper;
    private final DeviceAuditMapper auditMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceManagementOperationMapper operationMapper;
    private final long certificateOverlapSeconds;

    public DeviceRegistryService(DeviceRegistryMapper registryMapper, DeviceAuditMapper auditMapper,
            DeviceCertificateMapper certificateMapper, DeviceManagementOperationMapper operationMapper,
            @Value("${onecard.device.registry.certificate-overlap-seconds:300}") long certificateOverlapSeconds) {
        if (certificateOverlapSeconds < 1 || certificateOverlapSeconds > 900) {
            throw new IllegalArgumentException("Device certificate overlap must be between 1 and 900 seconds");
        }
        this.registryMapper = registryMapper;
        this.auditMapper = auditMapper;
        this.certificateMapper = certificateMapper;
        this.operationMapper = operationMapper;
        this.certificateOverlapSeconds = certificateOverlapSeconds;
    }

    @Transactional
    public DeviceRegistrationOutcome register(String tenantId, RegisterDeviceDTO request, String actorClientId) {
        String certificateFingerprint = request.certificateFingerprint().toLowerCase(Locale.ROOT);
        DeviceRecord existing = registryMapper.find(tenantId, request.terminalId());
        if (existing != null) return replayOrConflict(existing, request, certificateFingerprint, actorClientId);

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        DeviceRecord candidate = new DeviceRecord(tenantId, request.terminalId(), request.deviceType(),
                request.protocol(), certificateFingerprint, request.certificateSerialNumber(),
                request.certificateNotAfter().truncatedTo(ChronoUnit.MICROS), DeviceStatus.REGISTERED, now, now);
        boolean registryInserted = false;
        try {
            registryMapper.insert(candidate);
            registryInserted = true;
            certificateMapper.insertCurrent(candidate);
        } catch (DuplicateKeyException duplicate) {
            if (registryInserted) {
                if (certificateMapper.fingerprintExistsForUpdate(certificateFingerprint)) {
                    throw credentialConflict();
                }
                throw duplicate;
            }
            DeviceRecord raced = registryMapper.findForUpdate(tenantId, request.terminalId());
            if (raced != null) return replayOrConflict(raced, request, certificateFingerprint, actorClientId);
            if (certificateMapper.fingerprintExistsForUpdate(certificateFingerprint)) {
                throw credentialConflict();
            }
            throw duplicate;
        }

        auditMapper.append(tenantId, request.terminalId(), actorClientId,
                "DEVICE_REGISTRATION_CREATED", "REGISTERED", MDC.get("traceId"),
                "{\"certificateFingerprint\":\"" + certificateFingerprint + "\"}");
        return new DeviceRegistrationOutcome(toManagementVO(candidate), true);
    }

    @Transactional(readOnly = true)
    public DeviceManagementVO get(String tenantId, String terminalId) {
        DeviceRecord device = registryMapper.find(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        return toManagementVO(device);
    }

    @Transactional(readOnly = true)
    public DeviceRegistryPageVO list(String tenantId, DeviceRegistryQuery query) {
        if (query == null || query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new IllegalArgumentException("A non-negative page and page size from 1 to 100 are required");
        }
        List<DeviceManagementVO> items = registryMapper.findPage(tenantId, query).stream().map(DeviceRegistryService::toManagementVO).toList();
        return new DeviceRegistryPageVO(items, query.page(), query.size(), registryMapper.count(tenantId, query));
    }

    public DeviceRegistryVO getInternal(String tenantId, String terminalId) {
        DeviceManagementVO device = get(tenantId, terminalId);
        return new DeviceRegistryVO(device.tenantId(), device.terminalId(), device.deviceType(), device.protocol(),
                device.certificateFingerprint(), device.status(), device.registeredAt(), device.updatedAt());
    }

    @Transactional
    public DeviceManagementVO suspend(String tenantId, String terminalId, String idempotencyKey,
            DeviceLifecycleDTO request, String actorClientId) {
        return transitionStatus(tenantId, terminalId, idempotencyKey, request, actorClientId,
                DeviceStatus.SUSPENDED, "SUSPEND", null);
    }

    @Transactional
    public DeviceManagementVO revoke(String tenantId, String terminalId, String idempotencyKey,
            DeviceLifecycleDTO request, String actorClientId) {
        return transitionStatus(tenantId, terminalId, idempotencyKey, request, actorClientId,
                DeviceStatus.REVOKED, "REVOKE", null);
    }

    @Transactional
    public DeviceManagementVO resume(String tenantId, String terminalId, String idempotencyKey,
            DeviceLifecycleDTO request, String actorClientId) {
        return transitionStatus(tenantId, terminalId, idempotencyKey, request, actorClientId,
                DeviceStatus.REGISTERED, "RESUME", DeviceStatus.SUSPENDED);
    }

    @Transactional
    public DeviceManagementVO rotateCertificate(String tenantId, String terminalId, String idempotencyKey,
            RotateDeviceCertificateDTO request, String actorClientId) {
        DeviceRecord current = requireForUpdate(tenantId, terminalId);
        String fingerprint = request.certificateFingerprint().toLowerCase(Locale.ROOT);
        Instant certificateNotAfter = request.certificateNotAfter().truncatedTo(ChronoUnit.MICROS);
        String digest = requestDigest("ROTATE_CERTIFICATE", fingerprint + "\0"
                + request.certificateSerialNumber() + "\0" + certificateNotAfter + "\0" + request.reasonCode());
        DeviceManagementOperation existing = operationMapper.find(tenantId, terminalId, idempotencyKey);
        if (existing != null) return replayOperation(existing, "ROTATE_CERTIFICATE", digest, current);
        if (current.status() == DeviceStatus.REVOKED) {
            throw new BizException("DEVICE_STATE_CONFLICT", "A revoked device cannot rotate its certificate");
        }
        if (current.certificateFingerprint().equals(fingerprint) || certificateMapper.fingerprintExists(fingerprint)) {
            throw credentialConflict();
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant overlapUntil = now.plusSeconds(certificateOverlapSeconds);
        if (current.certificateNotAfter().isBefore(overlapUntil)) {
            overlapUntil = current.certificateNotAfter();
        }
        DeviceStatus rotatedStatus = current.status();
        DeviceRecord rotated = withCertificate(current, fingerprint, request.certificateSerialNumber(),
                certificateNotAfter, rotatedStatus, now);
        try {
            registryMapper.updateCertificate(tenantId, terminalId, fingerprint, request.certificateSerialNumber(),
                    certificateNotAfter, rotatedStatus, now);
            if (certificateMapper.replaceCurrent(tenantId, terminalId, current.certificateFingerprint(), overlapUntil,
                    now) != 1) {
                throw new IllegalStateException("Current device certificate history is inconsistent");
            }
            certificateMapper.insertCurrent(rotated);
        } catch (DuplicateKeyException duplicate) {
            throw credentialConflict();
        }
        saveOperation(tenantId, terminalId, idempotencyKey, "ROTATE_CERTIFICATE", digest, rotated);
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_CERTIFICATE_ROTATED", rotatedStatus.name(),
                MDC.get("traceId"), "{\"reasonCode\":\"" + request.reasonCode() + "\",\"previousFingerprint\":\""
                        + current.certificateFingerprint() + "\",\"newFingerprint\":\"" + fingerprint
                        + "\",\"overlapUntil\":\"" + overlapUntil + "\"}");
        return toManagementVO(rotated);
    }

    private DeviceManagementVO transitionStatus(String tenantId, String terminalId, String idempotencyKey,
            DeviceLifecycleDTO request, String actorClientId, DeviceStatus targetStatus, String action,
            DeviceStatus requiredCurrentStatus) {
        DeviceRecord current = requireForUpdate(tenantId, terminalId);
        String digest = requestDigest(action, request.reasonCode().name());
        DeviceManagementOperation existing = operationMapper.find(tenantId, terminalId, idempotencyKey);
        if (existing != null) return replayOperation(existing, action, digest, current);
        if (requiredCurrentStatus != null && current.status() != requiredCurrentStatus) {
            throw new BizException("DEVICE_STATE_CONFLICT", "Only a suspended device can be resumed");
        }
        if (current.status() == DeviceStatus.REVOKED && targetStatus != DeviceStatus.REVOKED) {
            throw new BizException("DEVICE_STATE_CONFLICT", "A revoked device cannot change lifecycle state");
        }

        boolean changed = current.status() != targetStatus;
        Instant updatedAt = changed ? Instant.now().truncatedTo(ChronoUnit.MICROS) : current.updatedAt();
        if (changed) {
            registryMapper.updateStatus(tenantId, terminalId, targetStatus, updatedAt);
            if (targetStatus == DeviceStatus.REVOKED) certificateMapper.revokeAll(tenantId, terminalId, updatedAt);
        }
        DeviceRecord updated = withStatus(current, targetStatus, updatedAt);
        saveOperation(tenantId, terminalId, idempotencyKey, action, digest, updated);
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_" + action,
                changed ? targetStatus.name() : "NO_CHANGE", MDC.get("traceId"),
                "{\"reasonCode\":\"" + request.reasonCode() + "\"}");
        return toManagementVO(updated);
    }

    private DeviceRecord requireForUpdate(String tenantId, String terminalId) {
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        return device;
    }

    private DeviceManagementVO replayOperation(DeviceManagementOperation operation, String action, String digest,
            DeviceRecord current) {
        if (!operation.action().equals(action) || !operation.requestDigest().equals(digest)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Idempotency key was already used for another request");
        }
        DeviceRecord result = new DeviceRecord(current.tenantId(), current.terminalId(), current.deviceType(),
                current.protocol(), operation.resultCertificateFingerprint(), current.certificateSerialNumber(),
                current.certificateNotAfter(), operation.resultStatus(), current.registeredAt(),
                operation.resultUpdatedAt());
        return toManagementVO(result);
    }

    private void saveOperation(String tenantId, String terminalId, String idempotencyKey, String action,
            String digest, DeviceRecord result) {
        operationMapper.insert(new DeviceManagementOperation(tenantId, terminalId, idempotencyKey, action, digest,
                result.status(), result.certificateFingerprint(), result.updatedAt()));
    }

    private static String requestDigest(String action, String canonicalRequest) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((action + "\0" + canonicalRequest).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static BizException credentialConflict() {
        return new BizException("DEVICE_CREDENTIAL_CONFLICT",
                "Certificate fingerprint has already been used by a device");
    }

    private static DeviceRecord withStatus(DeviceRecord current, DeviceStatus status, Instant updatedAt) {
        return new DeviceRecord(current.tenantId(), current.terminalId(), current.deviceType(), current.protocol(),
                current.certificateFingerprint(), current.certificateSerialNumber(), current.certificateNotAfter(),
                status, current.registeredAt(), updatedAt);
    }

    private static DeviceRecord withCertificate(DeviceRecord current, String fingerprint, String serialNumber,
            Instant certificateNotAfter, DeviceStatus status, Instant updatedAt) {
        return new DeviceRecord(current.tenantId(), current.terminalId(), current.deviceType(), current.protocol(),
                fingerprint, serialNumber, certificateNotAfter, status, current.registeredAt(), updatedAt);
    }

    private DeviceRegistrationOutcome replayOrConflict(DeviceRecord existing, RegisterDeviceDTO request,
            String certificateFingerprint, String actorClientId) {
        boolean identical = existing.deviceType() == request.deviceType()
                && existing.protocol() == request.protocol()
                && existing.certificateFingerprint().equals(certificateFingerprint)
                && existing.certificateSerialNumber().equals(request.certificateSerialNumber())
                && existing.certificateNotAfter().equals(request.certificateNotAfter().truncatedTo(ChronoUnit.MICROS));
        if (!identical) {
            throw new BizException("IDEMPOTENCY_CONFLICT",
                    "Registration content conflicts with existing device metadata");
        }
        auditMapper.append(existing.tenantId(), existing.terminalId(), actorClientId,
                "DEVICE_REGISTRATION_REPLAYED", "REPLAYED", MDC.get("traceId"), "{}");
        return new DeviceRegistrationOutcome(toManagementVO(existing), false);
    }

    private static DeviceManagementVO toManagementVO(DeviceRecord device) {
        return new DeviceManagementVO(device.tenantId(), device.terminalId(), device.deviceType(), device.protocol(),
                device.certificateFingerprint(), device.status(), device.registeredAt(), device.updatedAt());
    }
}
