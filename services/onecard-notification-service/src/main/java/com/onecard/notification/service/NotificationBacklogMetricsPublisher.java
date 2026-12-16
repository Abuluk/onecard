package com.onecard.notification.service;

import com.onecard.notification.config.NotificationMetrics;
import com.onecard.notification.mapper.NotificationDeliveryMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "true")
public class NotificationBacklogMetricsPublisher {
    private final NotificationDeliveryMapper deliveries;
    private final NotificationMetrics metrics;
    private final Clock clock;

    @Autowired
    public NotificationBacklogMetricsPublisher(NotificationDeliveryMapper deliveries, NotificationMetrics metrics) {
        this(deliveries, metrics, Clock.systemUTC());
    }

    NotificationBacklogMetricsPublisher(NotificationDeliveryMapper deliveries, NotificationMetrics metrics, Clock clock) {
        this.deliveries = deliveries;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${onecard.notification.metrics.backlog-refresh-ms:15000}",
            initialDelayString = "${onecard.notification.metrics.backlog-refresh-ms:15000}")
    public void refresh() {
        Instant now = clock.instant();
        Map<String, Long> counts = new LinkedHashMap<>();
        Instant oldestPendingCreate = null;
        for (NotificationDeliveryMapper.BacklogStatus status : deliveries.backlogStatusCounts()) {
            counts.put(status.status(), status.count());
            if (oldestPendingCreate == null || status.oldestCreateTime().isBefore(oldestPendingCreate)) {
                oldestPendingCreate = status.oldestCreateTime();
            }
        }
        long oldestAgeSeconds = oldestPendingCreate == null ? 0
                : Duration.between(oldestPendingCreate, now).getSeconds();
        metrics.updateBacklog(counts, deliveries.countOpenDeadLetters(), oldestAgeSeconds);
    }
}
