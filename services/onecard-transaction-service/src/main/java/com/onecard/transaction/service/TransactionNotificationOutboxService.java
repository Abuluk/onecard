package com.onecard.transaction.service;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.mapper.TransactionNotificationOutboxMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class TransactionNotificationOutboxService {
    private final TransactionNotificationOutboxMapper mapper;
    private final JsonMapper json;
    private final Clock clock;
    private final String tenantId;

    @Autowired
    public TransactionNotificationOutboxService(TransactionNotificationOutboxMapper mapper, JsonMapper json,
            @Value("${onecard.transaction.notification.outbox.tenant-id:default}") String tenantId) {
        this(mapper, json, Clock.systemUTC(), tenantId);
    }

    TransactionNotificationOutboxService(TransactionNotificationOutboxMapper mapper, JsonMapper json, Clock clock,
            String tenantId) {
        this.mapper = mapper;
        this.json = json;
        this.clock = clock;
        this.tenantId = tenantId;
    }

    public void record(TransactionDebit transaction, TransactionDebit.State next, String reason) {
        Instant now = clock.instant();
        long version = mapper.nextVersion(transaction.operationId());
        NotificationEventType eventType = next == TransactionDebit.State.NEED_REVIEW
                ? NotificationEventType.RISK_REVIEW_RESULT : NotificationEventType.CONSUMPTION_RECEIPT;
        String eventId = "transaction-notification:" + transaction.operationId() + ":" + version;
        var payload = json.createObjectNode().put("status", next.name())
                .put("amount", transaction.amount().toPlainString()).put("currency", transaction.currency().name())
                .put("occurredAt", transaction.occurredAt().toString());
        if (reason != null && !reason.isBlank()) payload.put("reasonCode", reason);
        NotificationEventDTO event = new NotificationEventDTO(eventId, 1, eventType, tenantId,
                "TRANSACTION_DEBIT", transaction.operationId(), version, transaction.occurredAt(), null,
                transaction.accountId().toString(), "transaction." + eventType.name().toLowerCase(),
                List.of(NotificationChannel.SMS), payload, "pending");
        event = new NotificationEventDTO(event.eventId(), event.schemaVersion(), event.eventType(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), event.occurredAt(), event.traceId(),
                event.recipientRef(), event.templateCode(), event.channels(), event.payload(),
                NotificationEventDigest.calculate(event, json));
        try {
            mapper.insert(event.eventId(), event.aggregateId(), event.aggregateVersion(), json.writeValueAsString(event), now);
        } catch (DuplicateKeyException ignored) {
            // A fenced state transition can be retried. The stable event identity makes the enqueue idempotent.
        }
    }
}
