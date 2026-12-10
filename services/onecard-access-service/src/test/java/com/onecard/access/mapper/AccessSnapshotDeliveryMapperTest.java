package com.onecard.access.mapper;

import com.onecard.access.entity.AccessSnapshotDelivery;
import com.onecard.access.entity.AccessSnapshotDeliveryStatus;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccessSnapshotDeliveryMapperTest {

    @Test
    void storesAnIdempotentSnapshotDeliveryAndAdvancesItToTheSubmittedState() {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:access_snapshot_delivery_mapper;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            Instant now = Instant.parse("2026-12-10T00:00:00Z");
            UUID snapshotId = UUID.randomUUID();
            UUID deliveryId = UUID.randomUUID();
            UUID commandId = UUID.randomUUID();
            jdbc.update("INSERT INTO access_policy_snapshot (snapshot_id, tenant_id, scope_ref, version, issued_at, "
                            + "expires_at, content_digest, payload_json, create_time, update_time) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    snapshotId.toString(), "school-a", "north-zone", 1, Timestamp.from(now),
                    Timestamp.from(now.plusSeconds(60)), "a".repeat(64), "{}", Timestamp.from(now), Timestamp.from(now));
            AccessSnapshotDeliveryMapper mapper = new AccessSnapshotDeliveryMapper(jdbc);
            AccessSnapshotDelivery delivery = delivery(deliveryId, snapshotId, now);

            assertThat(mapper.insertPending(delivery)).isTrue();
            assertThat(mapper.insertPending(delivery)).isFalse();
            assertThat(mapper.findByIdempotencyKeyForUpdate("school-a", "access-snapshot-test"))
                    .usingRecursiveComparison().isEqualTo(delivery);

            var claimed = mapper.findPendingForUpdate(now.plusSeconds(1), 10);
            assertThat(claimed).containsExactly(delivery);
            mapper.markDispatching(deliveryId, now.plusSeconds(1));
            mapper.markSubmitted(deliveryId, commandId, 4, now.plusSeconds(2));

            AccessSnapshotDelivery submitted = mapper.findById("school-a", deliveryId);
            assertThat(submitted.status()).isEqualTo(AccessSnapshotDeliveryStatus.SUBMITTED);
            assertThat(submitted.deviceCommandId()).isEqualTo(commandId);
            assertThat(submitted.deviceCommandVersion()).isEqualTo(4);
            assertThat(submitted.deliveryAttempts()).isEqualTo(1);
        } finally {
            dataSource.destroy();
        }
    }

    private static AccessSnapshotDelivery delivery(UUID deliveryId, UUID snapshotId, Instant now) {
        return new AccessSnapshotDelivery(deliveryId, "school-a", "access-snapshot-test", "b".repeat(64),
                "door-1", "controller-1", "north-zone", snapshotId, 1, "a".repeat(64), "{}",
                now.plusSeconds(60), AccessSnapshotDeliveryStatus.PENDING, null, null, 0, now,
                null, now, now);
    }
}
