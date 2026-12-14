package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.mapper.NotificationEventInboxMapper;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class NotificationAggregateOrderingConcurrencyTest {
    @Test
    void concurrentVersionsLeaveOnlyTheNewestVersionEligibleForDelivery() throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:notification_ordering_" + UUID.randomUUID()
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", "sa", "");
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        JsonMapper json = JsonMapper.builder().build();
        NotificationEventInboxService service = new NotificationEventInboxService(
                new NotificationEventInboxMapper(jdbc), json);
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<NotificationEventInboxService.ProcessingResult> older = executor.submit(() -> {
                start.await();
                return transaction.execute(status -> service.accept(event("event-v1", 1, json)));
            });
            Future<NotificationEventInboxService.ProcessingResult> newer = executor.submit(() -> {
                start.await();
                return transaction.execute(status -> service.accept(event("event-v2", 2, json)));
            });
            start.countDown();

            assertThat(older.get(15, TimeUnit.SECONDS)).isIn(NotificationEventInboxService.ProcessingResult.ACCEPTED,
                    NotificationEventInboxService.ProcessingResult.SUPPRESSED);
            assertThat(newer.get(15, TimeUnit.SECONDS))
                    .isEqualTo(NotificationEventInboxService.ProcessingResult.ACCEPTED);
        }

        assertThat(jdbc.queryForObject("SELECT latest_version FROM notification_aggregate_checkpoint "
                + "WHERE tenant_id = 'tenant-a' AND aggregate_type = 'CONSUMPTION' AND aggregate_id = 'consume-1'",
                Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_delivery d "
                + "JOIN notification_event_inbox e ON e.event_id = d.event_id "
                + "WHERE e.aggregate_version < 2 AND d.delivery_status IN ('PENDING', 'RETRY_WAITING')",
                Integer.class)).isZero();
    }

    private static NotificationEventDTO event(String eventId, long aggregateVersion, JsonMapper json) {
        NotificationEventDTO event = new NotificationEventDTO(eventId, 1,
                NotificationEventType.CONSUMPTION_RECEIPT, "tenant-a", "CONSUMPTION", "consume-1",
                aggregateVersion, Instant.parse("2026-12-14T05:59:00Z"), "trace-1", "recipient-1",
                "consumption.receipt", List.of(NotificationChannel.SMS, NotificationChannel.PUSH),
                json.createObjectNode().put("status", "COMPLETED"), "pending-digest");
        return new NotificationEventDTO(event.eventId(), event.schemaVersion(), event.eventType(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), event.occurredAt(),
                event.traceId(), event.recipientRef(), event.templateCode(), event.channels(), event.payload(),
                NotificationEventDigest.calculate(event, json));
    }
}
