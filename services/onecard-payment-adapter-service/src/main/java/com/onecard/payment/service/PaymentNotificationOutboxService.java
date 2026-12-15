package com.onecard.payment.service;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.mapper.PaymentNotificationOutboxMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PaymentNotificationOutboxService {
    private final PaymentNotificationOutboxMapper mapper;
    private final JsonMapper json;
    private final Clock clock;
    private final String tenantId;

    @Autowired
    public PaymentNotificationOutboxService(PaymentNotificationOutboxMapper mapper, JsonMapper json,
            @Value("${onecard.payment.notification.outbox.tenant-id:default}") String tenantId) {
        this(mapper, json, Clock.systemUTC(), tenantId);
    }

    PaymentNotificationOutboxService(PaymentNotificationOutboxMapper mapper, JsonMapper json, Clock clock,
            String tenantId) {
        this.mapper = mapper;
        this.json = json;
        this.clock = clock;
        this.tenantId = tenantId;
    }

    public void record(PaymentIntent payment) {
        if (payment == null) return;
        Instant now = clock.instant();
        long version = mapper.nextVersion(payment.paymentId().toString());
        String eventId = "payment-notification:" + payment.paymentId() + ":" + version;
        var payload = json.createObjectNode().put("paymentStatus", payment.platformStatus().name())
                .put("accountStatus", payment.accountStatus().name()).put("refundStatus", payment.refundStatus().name())
                .put("amount", payment.amount().toPlainString()).put("currency", payment.currency().name())
                .put("occurredAt", payment.updatedAt().toString());
        NotificationEventDTO event = new NotificationEventDTO(eventId, 1, NotificationEventType.PAYMENT_STATUS,
                tenantId, "PAYMENT_INTENT", payment.paymentId().toString(), version, payment.updatedAt(), null,
                payment.accountId().toString(), "payment.status", List.of(NotificationChannel.SMS), payload, "pending");
        event = new NotificationEventDTO(event.eventId(), event.schemaVersion(), event.eventType(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), event.occurredAt(), event.traceId(),
                event.recipientRef(), event.templateCode(), event.channels(), event.payload(),
                NotificationEventDigest.calculate(event, json));
        try {
            mapper.insert(event.eventId(), event.aggregateId(), event.aggregateVersion(), json.writeValueAsString(event), now);
        } catch (DuplicateKeyException ignored) {
            // Replaying the same durable payment state must not create a second notification event.
        }
    }
}
