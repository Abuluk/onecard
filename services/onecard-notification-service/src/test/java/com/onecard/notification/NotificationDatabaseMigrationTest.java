package com.onecard.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class NotificationDatabaseMigrationTest {
    @Test
    void migratesNotificationSchemaOnceAndKeepsTheEventIdentityUnique() throws SQLException {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:notification_migration;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        try {
            Flyway flyway = Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .load();

            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(2);
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("2");

            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            String insert = "INSERT INTO notification_event_inbox "
                    + "(event_id, schema_version, event_type, tenant_id, aggregate_type, aggregate_id, "
                    + "aggregate_version, occurred_at, recipient_ref, template_code, channels, payload_json, "
                    + "payload_digest, processing_status, received_at, create_time, update_time) VALUES "
                    + "('event-1', 1, 'CONSUMPTION_RECEIPT', 'tenant-a', 'CONSUMPTION', 'consume-1', 1, "
                    + "CURRENT_TIMESTAMP, 'recipient-1', 'consumption.receipt', 'SMS', '{}', "
                    + "'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa', 'RECEIVED', "
                    + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)";
            jdbc.execute(insert);
            assertThatThrownBy(() -> jdbc.execute(insert)).isInstanceOf(DataAccessException.class);

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_event_inbox", Integer.class))
                    .isEqualTo(1);
        } finally {
            dataSource.destroy();
        }
    }
}
