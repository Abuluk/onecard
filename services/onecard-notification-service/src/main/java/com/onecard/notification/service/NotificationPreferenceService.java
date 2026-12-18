package com.onecard.notification.service;

import com.onecard.common.exception.BizException;
import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.dto.NotificationPreferenceDTO;
import com.onecard.notification.mapper.NotificationPreferenceMapper;
import com.onecard.notification.vo.NotificationPreferenceVO;
import jakarta.validation.Valid;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class NotificationPreferenceService {
    private final NotificationPreferenceMapper mapper;
    private final Clock clock;

    @Autowired
    public NotificationPreferenceService(NotificationPreferenceMapper mapper) {
        this(mapper, Clock.systemUTC());
    }

    NotificationPreferenceService(NotificationPreferenceMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public List<NotificationPreferenceVO> list(String tenantId, String recipientRef, NotificationEventType eventType) {
        requireScope(tenantId, recipientRef);
        return mapper.list(tenantId, recipientRef, eventType);
    }

    public List<NotificationPreferenceVO> listForRecipient(String tenantId, String recipientRef) {
        requireScope(tenantId, recipientRef);
        return mapper.listForRecipient(tenantId, recipientRef);
    }

    public NotificationPreferenceVO update(@Valid NotificationPreferenceDTO request) {
        requireScope(request.tenantId(), request.recipientRef());
        mapper.upsert(request.tenantId(), request.recipientRef(), request.eventType(), request.channel(),
                request.enabled(), request.actorRef(), clock.instant());
        return mapper.find(request.tenantId(), request.recipientRef(), request.eventType(), request.channel());
    }

    public NotificationPreferenceVO setEnabled(String tenantId, String recipientRef, NotificationEventType eventType,
            NotificationChannel channel, boolean enabled, String actorRef) {
        return update(new NotificationPreferenceDTO(tenantId, recipientRef, eventType, channel, enabled, actorRef));
    }

    public boolean enabled(String tenantId, String recipientRef, NotificationEventType eventType,
            NotificationChannel channel) {
        NotificationPreferenceVO preference = mapper.find(tenantId, recipientRef, eventType, channel);
        return preference == null || preference.enabled();
    }

    private static void requireScope(String tenantId, String recipientRef) {
        if (tenantId == null || tenantId.isBlank() || recipientRef == null || recipientRef.isBlank()) {
            throw new BizException("VALIDATION_ERROR", "Tenant and recipient references are required");
        }
    }
}
