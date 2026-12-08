package com.onecard.transaction.mapper;

import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceConsumptionInboxMapperTest {

    @Test
    void onlyTreatsAnIdenticalMessageIdentityAndPayloadAsDuplicate() {
        var source = new SingleConnectionDataSource("jdbc:h2:mem:device_inbox_identity_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        DeviceConsumptionInboxMapper mapper = new DeviceConsumptionInboxMapper(new JdbcTemplate(source));
        String messageId = UUID.randomUUID().toString();
        String operationId = "school-a:terminal-a:" + messageId;
        Instant now = Instant.parse("2026-12-08T00:00:00Z");

        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId, now))
                .isEqualTo(DeviceConsumptionInboxMapper.Claim.NEW);
        mapper.processed(messageId, now);
        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId, now))
                .isEqualTo(DeviceConsumptionInboxMapper.Claim.DUPLICATE);
        assertThat(mapper.claim(messageId, "school-b", "terminal-a", 7, "a".repeat(64),
                "school-b:terminal-a:" + messageId, now)).isEqualTo(DeviceConsumptionInboxMapper.Claim.CONFLICT);
        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 8, "a".repeat(64), operationId, now))
                .isEqualTo(DeviceConsumptionInboxMapper.Claim.CONFLICT);
        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "b".repeat(64), operationId, now))
                .isEqualTo(DeviceConsumptionInboxMapper.Claim.CONFLICT);
        source.destroy();
    }

    @Test
    void serializesProcessingAndAllowsOnlyOnlineToOfflineModeTransition() {
        var source = new SingleConnectionDataSource("jdbc:h2:mem:device_inbox_transition_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        DeviceConsumptionInboxMapper mapper = new DeviceConsumptionInboxMapper(new JdbcTemplate(source));
        String messageId = UUID.randomUUID().toString();
        String operationId = "school-a:terminal-a:" + messageId;
        Instant now = Instant.parse("2026-12-08T00:00:00Z");

        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId,
                "ONLINE", now)).isEqualTo(DeviceConsumptionInboxMapper.Claim.NEW);
        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId,
                "ONLINE", now.plusSeconds(1))).isEqualTo(DeviceConsumptionInboxMapper.Claim.BUSY);
        mapper.processed(messageId, now.plusSeconds(2));

        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId,
                "OFFLINE", now.plusSeconds(3))).isEqualTo(DeviceConsumptionInboxMapper.Claim.NEW);
        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId,
                "OFFLINE", now.plusSeconds(4))).isEqualTo(DeviceConsumptionInboxMapper.Claim.BUSY);
        mapper.processed(messageId, now.plusSeconds(5));
        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId,
                "OFFLINE", now.plusSeconds(6))).isEqualTo(DeviceConsumptionInboxMapper.Claim.DUPLICATE);
        assertThat(mapper.claim(messageId, "school-a", "terminal-a", 7, "a".repeat(64), operationId,
                "ONLINE", now.plusSeconds(6))).isEqualTo(DeviceConsumptionInboxMapper.Claim.CONFLICT);
        source.destroy();
    }
}
