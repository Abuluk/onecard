package com.onecard.notification.service;

import com.onecard.common.exception.BizException;
import com.onecard.notification.mapper.NotificationDeliveryMapper;
import com.onecard.notification.vo.NotificationResultVO;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class NotificationQueryService {
    private final NotificationDeliveryMapper mapper;

    public NotificationQueryService(NotificationDeliveryMapper mapper) {
        this.mapper = mapper;
    }

    public NotificationResultVO get(UUID notificationId) {
        NotificationResultVO value = mapper.findResult(notificationId);
        if (value == null) throw new BizException("NOT_FOUND", "Notification result was not found");
        return value;
    }

    public List<NotificationResultVO> findByEvent(String eventId) {
        if (eventId == null || eventId.isBlank()) throw new BizException("VALIDATION_ERROR", "Event ID is required");
        return mapper.findByEvent(eventId, 100);
    }
}
