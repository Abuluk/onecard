package com.onecard.device.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.dto.SetDeviceOfflinePolicyDTO;
import com.onecard.device.entity.DeviceOfflinePolicyRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceOfflinePolicyMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.vo.DeviceOfflinePolicyConfigurationVO;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import com.onecard.device.vo.DeviceReservationReconciliationVO;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class DeviceOfflinePolicyService {

    private final DeviceOfflinePolicyMapper policyMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceAuditMapper auditMapper;
    private final AccountServiceClient account;
    private final DevicePayloadCodec payloadCodec;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public DeviceOfflinePolicyService(DeviceOfflinePolicyMapper policyMapper, DeviceRegistryMapper registryMapper,
            DeviceAuditMapper auditMapper, AccountServiceClient account, DevicePayloadCodec payloadCodec,
            JsonMapper jsonMapper, Clock clock) {
        this.policyMapper = policyMapper;
        this.registryMapper = registryMapper;
        this.auditMapper = auditMapper;
        this.account = account;
        this.payloadCodec = payloadCodec;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public DeviceOfflinePolicyVO set(String tenantId, String terminalId, UUID cardId,
            SetDeviceOfflinePolicyDTO request, String actorClientId) {
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null || device.status() != com.onecard.device.api.dto.DeviceStatus.ACTIVE) {
            throw new BizException("DEVICE_STATE_CONFLICT", "Offline policy requires an active registered device");
        }
        validateFreezeEntries(request.freezeEntries(), cardId);
        BigDecimal maximum = new BigDecimal(request.maxTransactionAmount());
        String freezeEntriesJson = payloadCodec.canonicalJson(request.freezeEntries());
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceOfflinePolicyRecord existing = policyMapper.find(tenantId, terminalId, cardId, true);

        Result<ReservationVO> result = account.getReservation(request.reservationId());
        requireAccountResponse(result);
        if (!isUsableReservation(result, terminalId, request.accountId(), cardId, now)
                || new BigDecimal(result.data().amount()).compareTo(maximum) < 0) {
            throw unavailableReservation();
        }

        DeviceOfflinePolicyRecord candidate = new DeviceOfflinePolicyRecord(tenantId, terminalId,
                request.accountId(), cardId, request.reservationId(), request.policyVersion(), maximum,
                freezeEntriesJson);
        boolean changed = false;
        if (existing == null) {
            try {
                policyMapper.insert(candidate, now);
                changed = true;
            } catch (DuplicateKeyException duplicate) {
                existing = policyMapper.find(tenantId, terminalId, cardId, true);
                if (existing == null) {
                    throw new BizException("DEVICE_EVENT_CONFLICT",
                            "Account reservation is already assigned to another offline policy");
                }
            }
        }
        if (existing != null) {
            DeviceOfflinePolicyRecord previous = existing;
            candidate = updateOrReplay(previous, candidate, now);
            changed = !previous.equals(candidate);
        }
        if (changed) {
            auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_OFFLINE_POLICY_UPDATED", "SUCCESS",
                    MDC.get("traceId"), "{\"policyVersion\":" + candidate.policyVersion() + "}");
        }
        return toVO(candidate, result.data());
    }

    public DeviceOfflinePolicyVO get(String tenantId, String terminalId, UUID cardId) {
        DeviceOfflinePolicyRecord policy = policyMapper.find(tenantId, terminalId, cardId, false);
        if (policy == null) throw new BizException("NOT_FOUND", "Offline policy was not found");
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Result<ReservationVO> result = account.getReservation(policy.reservationId());
        requireAccountResponse(result);
        if (!isUsableReservation(result, terminalId, policy.accountId(), cardId, now)) {
            throw unavailableReservation();
        }
        return toVO(policy, result.data());
    }

    public DeviceOfflinePolicyConfigurationVO getConfiguration(String tenantId, String terminalId, UUID cardId) {
        DeviceOfflinePolicyRecord policy = policyMapper.find(tenantId, terminalId, cardId, false);
        if (policy == null) throw new BizException("NOT_FOUND", "Offline policy was not found");
        Result<ReservationVO> result = account.getReservation(policy.reservationId());
        requireAccountResponse(result);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null
                || !matchesReservationIdentity(policy, result.data()) || result.data().status() == null
                || result.data().remainingAmount() == null) {
            throw unavailableReservation();
        }
        return new DeviceOfflinePolicyConfigurationVO(policy.accountId(), policy.cardId(), policy.reservationId(),
                policy.policyVersion(), result.data().status(), result.data().remainingAmount());
    }

    public DeviceReservationReconciliationVO releaseExpiredAfterReconciliation(String tenantId, String terminalId,
            UUID cardId, UUID reservationId) {
        DeviceOfflinePolicyRecord policy = policyMapper.find(tenantId, terminalId, cardId, false);
        if (policy == null || !policy.reservationId().equals(reservationId)) {
            throw unavailableReservation();
        }
        Result<ReservationVO> result = account.getReservation(reservationId);
        requireAccountResponse(result);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null
                || !matchesReservationIdentity(policy, result.data())) {
            throw unavailableReservation();
        }
        ReservationVO reservation = result.data();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (reservation.expiresAt() == null || reservation.expiresAt().isAfter(now)
                || reservation.status() == ReservationStatus.NEED_REVIEW) {
            return reconciliationVO(reservation);
        }
        BigDecimal remaining = new BigDecimal(reservation.remainingAmount());
        if (remaining.signum() == 0) return reconciliationVO(reservation);

        String releaseOperationId = "device-expiry:" + policyDigest(tenantId, terminalId, reservationId);
        Result<ReservationVO> released = account.releaseReservation(reservationId,
                new ReleaseReservationDTO(releaseOperationId, remaining.toPlainString(),
                        "Expired reservation released after terminal reconciliation"));
        requireAccountResponse(released);
        if (released == null || !"SUCCESS".equals(released.code()) || released.data() == null
                || !matchesReservationIdentity(policy, released.data())) {
            throw unavailableReservation();
        }
        return reconciliationVO(released.data());
    }

    private DeviceOfflinePolicyRecord updateOrReplay(DeviceOfflinePolicyRecord existing,
            DeviceOfflinePolicyRecord candidate, Instant now) {
        if (!existing.accountId().equals(candidate.accountId())) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Offline policy cannot change its account");
        }
        if (!existing.reservationId().equals(candidate.reservationId())) {
            requirePreviousReservationDepleted(existing);
        }
        if (candidate.policyVersion() < existing.policyVersion()) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Offline policy version cannot move backwards");
        }
        if (candidate.policyVersion() == existing.policyVersion()) {
            if (existing.maxTransactionAmount().compareTo(candidate.maxTransactionAmount()) != 0
                    || !existing.freezeEntriesJson().equals(candidate.freezeEntriesJson())) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Offline policy version was reused with different content");
            }
            return existing;
        }
        try {
            policyMapper.update(candidate, now);
        } catch (DuplicateKeyException conflict) {
            throw new BizException("DEVICE_EVENT_CONFLICT",
                    "Account reservation is already assigned to another offline policy");
        }
        return candidate;
    }

    private void requirePreviousReservationDepleted(DeviceOfflinePolicyRecord existing) {
        Result<ReservationVO> result = account.getReservation(existing.reservationId());
        requireAccountResponse(result);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null
                || !matchesReservationIdentity(existing, result.data())
                || result.data().status() == ReservationStatus.NEED_REVIEW) {
            throw new BizException("DEVICE_EVENT_CONFLICT",
                    "Offline policy can change reservations only after the previous reservation is resolved");
        }
        try {
            if (new BigDecimal(result.data().remainingAmount()).signum() != 0) {
                throw new BizException("DEVICE_EVENT_CONFLICT",
                        "Offline policy can change reservations only after the previous reservation is depleted");
            }
        } catch (NumberFormatException invalidAmount) {
            throw unavailableReservation();
        }
    }

    private static boolean matchesReservationIdentity(DeviceOfflinePolicyRecord policy, ReservationVO reservation) {
        return policy.reservationId().equals(reservation.reservationId())
                && policy.accountId().equals(reservation.accountId()) && policy.cardId().equals(reservation.cardId())
                && policy.terminalId().equals(reservation.deviceId()) && reservation.currency() == CurrencyCode.CNY;
    }

    private boolean isUsableReservation(Result<ReservationVO> result, String terminalId, UUID accountId, UUID cardId,
            Instant now) {
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) return false;
        ReservationVO reservation = result.data();
        try {
            return reservation.reservationId() != null && accountId.equals(reservation.accountId())
                    && cardId.equals(reservation.cardId()) && terminalId.equals(reservation.deviceId())
                    && reservation.currency() == CurrencyCode.CNY
                    && reservation.tokenVersion() > 0
                    && (reservation.expiresAt() == null || reservation.expiresAt().isAfter(now))
                    && reservation.status() != null
                    && (reservation.status() == ReservationStatus.ACTIVE
                            || reservation.status() == ReservationStatus.PARTIALLY_CLOSED)
                    && reservation.amount() != null && new BigDecimal(reservation.amount()).signum() > 0
                    && reservation.remainingAmount() != null
                    && new BigDecimal(reservation.remainingAmount()).signum() >= 0;
        } catch (NumberFormatException invalidAmount) {
            return false;
        }
    }

    private void validateFreezeEntries(JsonNode entries, UUID cardId) {
        if (entries == null || !entries.isArray()) {
            throw new BizException("VALIDATION_ERROR", "Freeze entries must be an array");
        }
        for (JsonNode entry : entries) {
            String entryCard = entry.path("cardId").asText(null);
            String reason = entry.path("reason").asText(null);
            JsonNode mode = entry.get("mode");
            try {
                if (!cardId.equals(UUID.fromString(entryCard)) || reason == null || reason.isBlank()
                        || reason.length() > 128 || mode == null || !mode.isIntegralNumber()
                        || mode.intValue() < 0 || mode.intValue() > 4) {
                    throw new IllegalArgumentException();
                }
            } catch (RuntimeException invalidEntry) {
                throw new BizException("VALIDATION_ERROR", "Freeze entry is invalid for this card");
            }
        }
    }

    private DeviceOfflinePolicyVO toVO(DeviceOfflinePolicyRecord policy, ReservationVO reservation) {
        JsonNode freezeEntries;
        try {
            freezeEntries = jsonMapper.readTree(policy.freezeEntriesJson());
        } catch (Exception exception) {
            throw new IllegalStateException("Stored offline policy is invalid", exception);
        }
        return new DeviceOfflinePolicyVO(policy.policyVersion(), policy.accountId(), policy.cardId(),
                policy.reservationId(), reservation.tokenVersion(), minorUnits(reservation.amount()),
                minorUnits(reservation.remainingAmount()), minorUnits(policy.maxTransactionAmount()),
                reservation.expiresAt(), freezeEntries);
    }

    private static String minorUnits(String amount) {
        return minorUnits(new BigDecimal(amount));
    }

    private static String minorUnits(BigDecimal amount) {
        return amount.movePointRight(2).toBigIntegerExact().toString();
    }

    private static String policyDigest(String tenantId, String terminalId, UUID reservationId) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((tenantId + "\0" + terminalId + "\0" + reservationId)
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static DeviceReservationReconciliationVO reconciliationVO(ReservationVO reservation) {
        return new DeviceReservationReconciliationVO(reservation.reservationId(), reservation.status().name(),
                reservation.remainingAmount());
    }

    private static BizException unavailableReservation() {
        return new BizException("OFFLINE_RESERVATION_UNAVAILABLE",
                "Account reservation is inactive or does not match the device policy");
    }

    private static void requireAccountResponse(Result<ReservationVO> result) {
        if (result == null || "ACCOUNT_UNAVAILABLE".equals(result.code())) {
            throw new BizException("TRANSACTION_UNAVAILABLE", "Account reservation could not be confirmed");
        }
    }
}
