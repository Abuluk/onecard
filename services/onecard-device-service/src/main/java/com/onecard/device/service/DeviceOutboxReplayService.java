package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.entity.DeviceOutboxReplayOperation;
import com.onecard.device.entity.DeviceOutboxState;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceOutboxReplayMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.vo.DeviceOutboxReplayVO;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class DeviceOutboxReplayService {

    private final DeviceOutboxMapper outboxMapper;
    private final DeviceOutboxReplayMapper replayMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceAuditMapper auditMapper;
    private final Clock clock;

    public DeviceOutboxReplayService(DeviceOutboxMapper outboxMapper, DeviceOutboxReplayMapper replayMapper,
            DeviceRegistryMapper registryMapper, DeviceAuditMapper auditMapper, Clock clock) {
        this.outboxMapper = outboxMapper;
        this.replayMapper = replayMapper;
        this.registryMapper = registryMapper;
        this.auditMapper = auditMapper;
        this.clock = clock;
    }

    @Transactional
    public DeviceOutboxReplayOutcome replay(String tenantId, String terminalId, UUID eventId,
            String idempotencyKey, String actorClientId) {
        if (registryMapper.findForUpdate(tenantId, terminalId) == null) {
            throw new BizException("NOT_FOUND", "Device registry entry was not found");
        }
        DeviceOutboxReplayOperation existing = replayMapper.find(tenantId, terminalId, idempotencyKey);
        if (existing != null) {
            if (!existing.eventId().equals(eventId)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Idempotency key was used for another outbox event");
            }
            return new DeviceOutboxReplayOutcome(toVO(existing), false);
        }

        DeviceOutboxState outbox = outboxMapper.findForReplayForUpdate(tenantId, terminalId, eventId);
        if (outbox == null) throw new BizException("NOT_FOUND", "Device outbox event was not found");
        if (!"MANUAL_REVIEW".equals(outbox.deliveryStatus())) {
            throw new BizException("DEVICE_OUTBOX_CONFLICT", "Only events in manual review can be replayed");
        }

        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (outboxMapper.queueManualReviewReplay(tenantId, terminalId, eventId, now) != 1) {
            throw new BizException("DEVICE_OUTBOX_CONFLICT", "Device outbox event changed before it could be replayed");
        }
        DeviceOutboxReplayOperation operation = new DeviceOutboxReplayOperation(tenantId, terminalId, idempotencyKey,
                eventId, actorClientId, outbox.attempts(), now);
        replayMapper.insert(operation);
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_OUTBOX_REPLAYED", "PENDING",
                MDC.get("traceId"), "{\"eventId\":\"" + eventId + "\",\"previousAttempts\":"
                        + outbox.attempts() + "}");
        return new DeviceOutboxReplayOutcome(toVO(operation), true);
    }

    private static DeviceOutboxReplayVO toVO(DeviceOutboxReplayOperation operation) {
        return new DeviceOutboxReplayVO(operation.eventId(), "PENDING", operation.previousAttempts(),
                operation.replayedAt());
    }
}
