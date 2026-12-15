package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.dto.NotificationPreferenceDTO;
import com.onecard.notification.mapper.NotificationPreferenceMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class NotificationPreferenceServiceTest {
    private final SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
            "jdbc:h2:mem:notification_preference_test;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
    private NotificationPreferenceService service;

    @BeforeEach
    void setUp() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        service = new NotificationPreferenceService(new NotificationPreferenceMapper(new JdbcTemplate(dataSource)),
                Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void updatesAndReadsAnUnsubscribeIdempotently() {
        NotificationPreferenceDTO request = new NotificationPreferenceDTO("tenant-a", "recipient-a",
                NotificationEventType.CONSUMPTION_RECEIPT, NotificationChannel.SMS, false, "operator-1");

        assertThat(service.update(request).enabled()).isFalse();
        assertThat(service.update(request).enabled()).isFalse();
        assertThat(service.enabled("tenant-a", "recipient-a", NotificationEventType.CONSUMPTION_RECEIPT,
                NotificationChannel.SMS)).isFalse();
        assertThat(service.list("tenant-a", "recipient-a", NotificationEventType.CONSUMPTION_RECEIPT)).hasSize(1);
    }
}
