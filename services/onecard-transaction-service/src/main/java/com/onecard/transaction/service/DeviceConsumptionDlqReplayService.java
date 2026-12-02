package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.entity.DeviceConsumptionDlqReplayOperation;
import com.onecard.transaction.mapper.DeviceConsumptionDlqReplayMapper;
import com.onecard.transaction.service.DeviceConsumptionDeadLetterReader.DeadLetterMessage;
import com.onecard.transaction.vo.DeviceConsumptionDlqReplayVO;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import com.onecard.device.api.dto.DeviceEventDTO;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = {"spring.flyway.enabled", "onecard.transaction.device-consumer.dlq-replay.enabled"},
        havingValue = "true")
public class DeviceConsumptionDlqReplayService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceConsumptionDlqReplayService.class);
    private static final long REPLAY_LEASE_SECONDS = 120;

    private final DeviceConsumptionDeadLetterReader deadLetterReader;
    private final DeviceConsumptionDlqReplayMapper replayMapper;
    private final DeviceConsumptionEventHandler eventHandler;
    private final Clock clock;
    private final Counter replayed;
    private final Counter duplicates;
    private final Counter failures;

    public DeviceConsumptionDlqReplayService(DeviceConsumptionDeadLetterReader deadLetterReader,
            DeviceConsumptionDlqReplayMapper replayMapper, DeviceConsumptionEventHandler eventHandler, Clock clock,
            MeterRegistry meterRegistry) {
        this.deadLetterReader = deadLetterReader;
        this.replayMapper = replayMapper;
        this.eventHandler = eventHandler;
        this.clock = clock;
        this.replayed = replayCounter(meterRegistry, "REPLAYED");
        this.duplicates = replayCounter(meterRegistry, "DUPLICATE");
        this.failures = replayCounter(meterRegistry, "FAILED");
    }

    public DeviceConsumptionDlqReplayVO replay(UUID messageId, String idempotencyKey, String actorClientId) {
        Instant now = clock.instant();
        DeviceConsumptionDlqReplayOperation previous = replayMapper.find(idempotencyKey);
        if (previous != null) {
            validateSameRequest(previous, messageId, actorClientId);
            if (!"IN_PROGRESS".equals(previous.replayStatus())) return toVO(previous);
            if (previous.leaseUntil() != null && previous.leaseUntil().isAfter(now)) {
                throw replayInProgress();
            }
        }

        DeadLetterMessage message = deadLetterReader.find(messageId)
                .orElseThrow(() -> new BizException("NOT_FOUND", "Transaction DLQ message was not found"));
        if (!messageId.toString().equals(message.messageKey())) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "DLQ message key does not match the requested event ID");
        }
        String payloadDigest = sha256(message.body());
        if (previous != null && !previous.payloadDigest().equals(payloadDigest)) {
            throw idempotencyConflict();
        }
        DeviceConsumptionDlqReplayOperation operation = claim(message, messageId, idempotencyKey, payloadDigest,
                actorClientId, now, previous);
        if (!"IN_PROGRESS".equals(operation.replayStatus())) return toVO(operation);

        try {
            DeviceEventDTO event = eventHandler.validate(message.body());
            if (!messageId.equals(event.messageId())) {
                throw new BizException("DEVICE_EVENT_CONFLICT", "DLQ event ID does not match its broker key");
            }
            DeviceConsumptionEventHandler.HandleResult result = eventHandler.handle(message.body());
            String status = result == DeviceConsumptionEventHandler.HandleResult.DUPLICATE ? "DUPLICATE" : "REPLAYED";
            if (!finish(idempotencyKey, status, null, clock.instant())) {
                throw new IllegalStateException("DLQ replay completion could not be recorded");
            }
            if (result == DeviceConsumptionEventHandler.HandleResult.DUPLICATE) {
                duplicates.increment();
            } else {
                replayed.increment();
            }
        } catch (RuntimeException exception) {
            String failureType = exception.getClass().getSimpleName();
            if (!finish(idempotencyKey, "FAILED", failureType, clock.instant())) {
                throw new IllegalStateException("DLQ replay failure could not be recorded", exception);
            }
            failures.increment();
            LOGGER.warn("Device consumption DLQ replay failed messageId={} actor={} errorType={}", messageId,
                    actorClientId, failureType);
        }
        DeviceConsumptionDlqReplayOperation completed = replayMapper.find(idempotencyKey);
        if (completed == null) throw new IllegalStateException("DLQ replay audit record disappeared");
        return toVO(completed);
    }

    public DeviceConsumptionDlqReplayVO get(UUID messageId, String idempotencyKey) {
        DeviceConsumptionDlqReplayOperation operation = replayMapper.find(idempotencyKey);
        if (operation == null || !operation.messageId().equals(messageId)) {
            throw new BizException("NOT_FOUND", "DLQ replay operation was not found");
        }
        return toVO(operation);
    }

    private DeviceConsumptionDlqReplayOperation claim(DeadLetterMessage message, UUID messageId,
            String idempotencyKey, String payloadDigest, String actorClientId, Instant now,
            DeviceConsumptionDlqReplayOperation previous) {
        Instant leaseUntil = now.plusSeconds(REPLAY_LEASE_SECONDS);
        if (previous == null) {
            try {
                replayMapper.insert(new DeviceConsumptionDlqReplayOperation(idempotencyKey, messageId,
                        message.brokerMessageId(), message.retryTopic(), payloadDigest, actorClientId, MDC.get("traceId"),
                        "IN_PROGRESS", 1, leaseUntil, null, null), now);
                DeviceConsumptionDlqReplayOperation inserted = replayMapper.find(idempotencyKey);
                if (inserted == null) throw new IllegalStateException("DLQ replay audit record was not persisted");
                return inserted;
            } catch (DuplicateKeyException duplicate) {
                previous = replayMapper.find(idempotencyKey);
                if (previous == null) throw idempotencyConflict();
                validateSameRequest(previous, messageId, actorClientId);
            }
        }
        if (!previous.payloadDigest().equals(payloadDigest)) throw idempotencyConflict();
        if (!"IN_PROGRESS".equals(previous.replayStatus())) return previous;
        if (replayMapper.renewExpiredLease(idempotencyKey, now, leaseUntil) != 1) {
            DeviceConsumptionDlqReplayOperation current = replayMapper.find(idempotencyKey);
            if (current != null && !"IN_PROGRESS".equals(current.replayStatus())) return current;
            throw replayInProgress();
        }
        return replayMapper.find(idempotencyKey);
    }

    private boolean finish(String idempotencyKey, String status, String failureType, Instant now) {
        return replayMapper.complete(idempotencyKey, status, failureType, now) == 1;
    }

    private static void validateSameRequest(DeviceConsumptionDlqReplayOperation previous, UUID messageId,
            String actorClientId) {
        if (!previous.messageId().equals(messageId) || !previous.actorClientId().equals(actorClientId)) {
            throw idempotencyConflict();
        }
    }

    private static DeviceConsumptionDlqReplayVO toVO(DeviceConsumptionDlqReplayOperation operation) {
        return new DeviceConsumptionDlqReplayVO(operation.messageId(), operation.replayStatus(), operation.attempt(),
                operation.completedAt(), operation.failureType());
    }

    private static Counter replayCounter(MeterRegistry meterRegistry, String result) {
        return Counter.builder("onecard_transaction_device_consumption_dlq_replays_total")
                .description("Audited device-consumption DLQ replay results")
                .tag("result", result)
                .register(meterRegistry);
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static BizException idempotencyConflict() {
        return new BizException("IDEMPOTENCY_CONFLICT", "Idempotency key was already used for another DLQ request");
    }

    private static BizException replayInProgress() {
        return new BizException("DEVICE_DLQ_REPLAY_IN_PROGRESS", "DLQ replay is already in progress");
    }
}
