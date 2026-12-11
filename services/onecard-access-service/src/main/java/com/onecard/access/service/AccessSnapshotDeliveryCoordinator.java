package com.onecard.access.service;

import com.onecard.access.entity.AccessSnapshotDelivery;
import com.onecard.access.entity.AccessSnapshotDeliveryStatus;
import com.onecard.access.mapper.AccessSnapshotDeliveryMapper;
import com.onecard.device.api.DeviceAccessSnapshotApi;
import com.onecard.device.api.dto.AccessSnapshotCommandCreateDTO;
import com.onecard.device.api.dto.AccessSnapshotCommandVO;
import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.common.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

@Service
public class AccessSnapshotDeliveryCoordinator {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccessSnapshotDeliveryCoordinator.class);
    private static final int BATCH_SIZE_MAXIMUM = 500;

    private final AccessSnapshotDeliveryMapper deliveryMapper;
    private final AccessSnapshotRefreshCoordinator refreshCoordinator;
    private final AccessSnapshotDeliveryAuditService auditService;
    private final DeviceAccessSnapshotApi deviceApi;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public AccessSnapshotDeliveryCoordinator(AccessSnapshotDeliveryMapper deliveryMapper,
            AccessSnapshotRefreshCoordinator refreshCoordinator, AccessSnapshotDeliveryAuditService auditService,
            DeviceAccessSnapshotApi deviceApi,
            JsonMapper jsonMapper, Clock clock,
            DataSourceTransactionManager transactionManager) {
        this.deliveryMapper = deliveryMapper;
        this.refreshCoordinator = refreshCoordinator;
        this.auditService = auditService;
        this.deviceApi = deviceApi;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public int processBatch(int limit) {
        if (limit < 1 || limit > BATCH_SIZE_MAXIMUM) {
            throw new IllegalArgumentException("Snapshot delivery batch size must be between 1 and 500");
        }
        refreshCoordinator.processBatch(limit);
        List<AccessSnapshotDelivery> pending = claimPending(limit);
        for (AccessSnapshotDelivery delivery : pending) dispatch(delivery);
        for (AccessSnapshotDelivery delivery : submitted(limit)) poll(delivery);
        return pending.size();
    }

    private List<AccessSnapshotDelivery> claimPending(int limit) {
        return transactions.execute(status -> {
            Instant claimedAt = now();
            List<AccessSnapshotDelivery> pending = deliveryMapper.findPendingForUpdate(claimedAt, limit);
            pending.forEach(delivery -> {
                if (deliveryMapper.markDispatching(delivery.deliveryId(), claimedAt) != 1) {
                    throw new IllegalStateException("Snapshot delivery claim changed while being acquired");
                }
                auditService.append(delivery.tenantId(), delivery.doorId(), delivery.deliveryId(),
                        "ACCESS_DELIVERY_WORKER", "system:access-snapshot-delivery-worker",
                        "DEVICE_COMMAND_DISPATCHING", claimedAt,
                        Map.of("attempt", delivery.deliveryAttempts() + 1));
            });
            return pending;
        });
    }

    private List<AccessSnapshotDelivery> submitted(int limit) {
        return transactions.execute(status -> deliveryMapper.findSubmitted(limit));
    }

    private void dispatch(AccessSnapshotDelivery delivery) {
        Instant attemptedAt = now();
        if (!delivery.expiresAt().isAfter(attemptedAt)) {
            completeDispatchFailure(delivery, "SNAPSHOT_EXPIRED");
            return;
        }

        try {
            JsonNode signedSnapshot = jsonMapper.readTree(delivery.signedSnapshotJson());
            JsonNode signedCredentialSnapshot = signedSnapshot.has("signedSnapshot")
                    ? signedSnapshot.get("signedCredentialSnapshot") : null;
            JsonNode signedConsumptionSnapshot = signedSnapshot.has("signedSnapshot")
                    ? signedSnapshot.get("signedConsumptionSnapshot") : null;
            JsonNode permissionSnapshot = signedSnapshot.has("signedSnapshot")
                    ? signedSnapshot.get("signedSnapshot") : signedSnapshot;
            AccessSnapshotCommandCreateDTO request = new AccessSnapshotCommandCreateDTO(delivery.snapshotId(),
                    delivery.scopeRef(), delivery.snapshotVersion(), delivery.snapshotDigest(), delivery.expiresAt(),
                    permissionSnapshot, signedCredentialSnapshot, signedConsumptionSnapshot);
            Result<AccessSnapshotCommandVO> result = deviceApi.createAccessSnapshotCommand(delivery.tenantId(),
                    delivery.deviceId(), "access-snapshot-" + delivery.snapshotId(), request);
            AccessSnapshotCommandVO command = result == null ? null : result.data();
            if (result == null || !"SUCCESS".equals(result.code()) || !isExpectedCommand(delivery, command)) {
                retryDispatch(delivery, failureCode(result));
                return;
            }
            transactions.executeWithoutResult(status -> {
                Instant changedAt = now();
                if (deliveryMapper.markSubmitted(delivery.deliveryId(), command.commandId(), command.commandVersion(),
                        changedAt) != 1) {
                    throw new IllegalStateException("Snapshot delivery changed before command submission completed");
                }
                auditService.append(delivery.tenantId(), delivery.doorId(), delivery.deliveryId(),
                        "ACCESS_DELIVERY_WORKER", "system:access-snapshot-delivery-worker",
                        "DEVICE_COMMAND_SUBMITTED", changedAt,
                        Map.of("commandId", command.commandId().toString(), "commandVersion",
                                command.commandVersion()));
            });
        } catch (RuntimeException exception) {
            LOGGER.warn("Access snapshot command submission failed for delivery {} ({})",
                    delivery.deliveryId(), exception.getClass().getSimpleName());
            retryDispatch(delivery, "DEVICE_UNAVAILABLE");
        }
    }

    private void poll(AccessSnapshotDelivery delivery) {
        try {
            Result<AccessSnapshotCommandVO> result = deviceApi.getAccessSnapshotCommand(delivery.tenantId(),
                    delivery.deviceId(), delivery.deviceCommandId());
            AccessSnapshotCommandVO command = result == null ? null : result.data();
            if (result == null || !"SUCCESS".equals(result.code()) || command == null
                    || !delivery.deviceCommandId().equals(command.commandId())) {
                return;
            }
            completeFromCommand(delivery, command);
        } catch (RuntimeException exception) {
            LOGGER.warn("Access snapshot command status query failed for delivery {} ({})",
                    delivery.deliveryId(), exception.getClass().getSimpleName());
        }
    }

    private void completeFromCommand(AccessSnapshotDelivery delivery, AccessSnapshotCommandVO command) {
        if (command.status() == DeviceCommandStatus.ACKNOWLEDGED) {
            if (command.acknowledgementResult() == DeviceCommandAckResult.APPLIED) {
                if (acknowledgementMatches(delivery, command.acknowledgementPayload())) {
                    markStatus(delivery, AccessSnapshotDeliveryStatus.APPLIED, null);
                } else {
                    markStatus(delivery, AccessSnapshotDeliveryStatus.REJECTED, "ACK_MISMATCH");
                }
            } else if (command.acknowledgementResult() == DeviceCommandAckResult.REJECTED
                    || command.acknowledgementResult() == DeviceCommandAckResult.UNSUPPORTED) {
                markStatus(delivery, AccessSnapshotDeliveryStatus.REJECTED, "DEVICE_REJECTED");
            } else if (command.acknowledgementResult() == DeviceCommandAckResult.EXPIRED) {
                markStatus(delivery, AccessSnapshotDeliveryStatus.FAILED, "DEVICE_EXPIRED");
            }
        } else if (command.status() == DeviceCommandStatus.EXPIRED
                || command.status() == DeviceCommandStatus.FAILED
                || command.status() == DeviceCommandStatus.DEAD_LETTERED
                || command.status() == DeviceCommandStatus.CANCELLED) {
            markStatus(delivery, AccessSnapshotDeliveryStatus.FAILED, command.status().name());
        }
    }

    private boolean acknowledgementMatches(AccessSnapshotDelivery delivery, JsonNode payload) {
        if (payload == null || !payload.isObject()) return false;
        JsonNode version = payload.get("snapshotVersion");
        JsonNode digest = payload.get("snapshotDigest");
        boolean permissionMatches = version != null && version.canConvertToLong()
                && version.longValue() == delivery.snapshotVersion()
                && digest != null && delivery.snapshotDigest().equals(digest.stringValue());
        if (!permissionMatches) return false;
        try {
            JsonNode bundle = jsonMapper.readTree(delivery.signedSnapshotJson());
            if (!bundle.has("signedSnapshot")) return false;
            JsonNode signedCredentialSnapshot = bundle.get("signedCredentialSnapshot");
            if (signedCredentialSnapshot != null && !signedCredentialSnapshot.isNull()) {
                JsonNode credentialPayload = signedCredentialSnapshot.path("payload");
                JsonNode credentialVersion = payload.get("credentialSnapshotVersion");
                JsonNode credentialDigest = payload.get("credentialSnapshotDigest");
                boolean credentialMatches = credentialVersion != null && credentialVersion.canConvertToLong()
                        && credentialVersion.longValue() == credentialPayload.path("version").longValue()
                        && credentialDigest != null
                        && signedCredentialSnapshot.path("contentDigest").asText().equals(credentialDigest.asText());
                if (!credentialMatches) return false;
            }
            JsonNode consumptionSnapshot = bundle.get("signedConsumptionSnapshot");
            if (consumptionSnapshot == null || consumptionSnapshot.isNull()) return true;
            JsonNode consumptionPayload = consumptionSnapshot.path("payload");
            JsonNode consumptionVersion = payload.get("consumptionSnapshotVersion");
            JsonNode consumptionDigest = payload.get("consumptionSnapshotDigest");
            return consumptionVersion != null && consumptionVersion.canConvertToLong()
                    && consumptionVersion.longValue() == consumptionPayload.path("version").longValue()
                    && consumptionDigest != null
                    && consumptionSnapshot.path("contentDigest").asText().equals(consumptionDigest.asText());
        } catch (Exception exception) {
            return false;
        }
    }

    private boolean isExpectedCommand(AccessSnapshotDelivery delivery, AccessSnapshotCommandVO command) {
        return command != null && command.commandId() != null && command.commandVersion() > 0
                && delivery.tenantId().equals(command.tenantId()) && delivery.deviceId().equals(command.terminalId());
    }

    private void retryDispatch(AccessSnapshotDelivery delivery, String errorCode) {
        Instant changedAt = now();
        if (!delivery.expiresAt().isAfter(changedAt)) {
            completeDispatchFailure(delivery, "SNAPSHOT_EXPIRED");
            return;
        }
        int attempt = delivery.deliveryAttempts() + 1;
        long retrySeconds = Math.min(600, 5L << Math.min(attempt - 1, 7));
        Instant nextAttempt = changedAt.plus(Duration.ofSeconds(retrySeconds));
        transactions.executeWithoutResult(status -> {
            if (deliveryMapper.markPending(delivery.deliveryId(), nextAttempt, errorCode, changedAt) != 1) return;
            auditService.append(delivery.tenantId(), delivery.doorId(), delivery.deliveryId(),
                    "ACCESS_DELIVERY_WORKER", "system:access-snapshot-delivery-worker",
                    "DEVICE_COMMAND_RETRY_SCHEDULED", changedAt, Map.of("errorCode", errorCode,
                            "nextAttemptAt", nextAttempt.toString()));
        });
    }

    private void completeDispatchFailure(AccessSnapshotDelivery delivery, String errorCode) {
        transactions.executeWithoutResult(status -> {
            Instant changedAt = now();
            int updated = deliveryMapper.markFailed(delivery.deliveryId(), errorCode, changedAt);
            if (updated != 1) return;
            auditService.append(delivery.tenantId(), delivery.doorId(), delivery.deliveryId(),
                    "ACCESS_DELIVERY_WORKER", "system:access-snapshot-delivery-worker",
                    "SNAPSHOT_DELIVERY_FAILED", changedAt, Map.of("errorCode", errorCode));
        });
    }

    private void markStatus(AccessSnapshotDelivery delivery, AccessSnapshotDeliveryStatus nextStatus,
            String errorCode) {
        transactions.executeWithoutResult(status -> {
            Instant changedAt = now();
            int updated = deliveryMapper.markStatus(delivery.deliveryId(), nextStatus, errorCode, changedAt);
            if (updated != 1) return;
            Map<String, String> details = errorCode == null ? Map.of("status", nextStatus.name())
                    : Map.of("status", nextStatus.name(), "errorCode", errorCode);
            auditService.append(delivery.tenantId(), delivery.doorId(), delivery.deliveryId(),
                    "ACCESS_DELIVERY_WORKER", "system:access-snapshot-delivery-worker",
                    "SNAPSHOT_DELIVERY_" + nextStatus.name(), changedAt, details);
        });
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String failureCode(Result<?> result) {
        if (result == null) return "DEVICE_UNAVAILABLE";
        String code = result.code();
        return code != null && code.matches("^[A-Z0-9_]{1,64}$") ? code : "DEVICE_REJECTED_REQUEST";
    }
}
