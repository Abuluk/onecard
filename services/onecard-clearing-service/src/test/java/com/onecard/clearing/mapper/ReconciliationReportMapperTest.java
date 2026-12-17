package com.onecard.clearing.mapper;

import com.onecard.clearing.dto.ReconciliationReportQuery;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class ReconciliationReportMapperTest {

    @Test
    void filtersBatchesAndPagesWithStableTimestampAndIdCursor() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:clearing_report_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .schemas("PUBLIC").defaultSchema("PUBLIC").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Instant registeredAt = Instant.parse("2026-12-16T12:00:00Z");
        UUID firstId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID secondId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        LocalDate businessDay = LocalDate.parse("2026-12-16");
        insertImport(jdbc, firstId, "ALIPAY_DEV", "first", "MANUAL_REVIEW", businessDay, registeredAt);
        insertImport(jdbc, secondId, "ALIPAY_DEV", "second", "MANUAL_REVIEW", businessDay, registeredAt);
        insertImport(jdbc, UUID.randomUUID(), "ALIPAY_PRECREATE_DEV", "other-channel", "MANUAL_REVIEW",
                businessDay.minusDays(1), registeredAt);
        insertImport(jdbc, UUID.randomUUID(), "ALIPAY_DEV", "other-status", "MATCHED", businessDay, registeredAt);
        UUID upperBoundId = UUID.randomUUID();
        insertImport(jdbc, upperBoundId, "ALIPAY_DEV", "upper-bound", "MANUAL_REVIEW", businessDay,
                registeredAt.plusSeconds(1));
        insertBillDifference(jdbc, firstId, "AMOUNT_MISMATCH", registeredAt);
        insertBillDifference(jdbc, secondId, "AMOUNT_MISMATCH", registeredAt);
        insertBillDifference(jdbc, upperBoundId, "AMOUNT_MISMATCH", registeredAt.plusSeconds(1));
        insertSourceDifference(jdbc, firstId, "ACCOUNT_JOURNAL", "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION", registeredAt);

        ReconciliationReportMapper mapper = new ReconciliationReportMapper(jdbc);
        ReconciliationReportQuery query = new ReconciliationReportQuery(registeredAt.minusSeconds(1),
                registeredAt.plusSeconds(1), businessDay, "ALIPAY_DEV", "MANUAL_REVIEW", "AMOUNT_MISMATCH",
                registeredAt.plusSeconds(1), null, null, 1);
        var firstPage = mapper.findPage(query);

        assertThat(firstPage.items()).singleElement().satisfies(batch -> {
            assertThat(batch.importId()).isEqualTo(firstId);
            assertThat(batch.batchId()).isEqualTo("first");
            assertThat(batch.businessDay()).isEqualTo(businessDay);
        });
        assertThat(firstPage.hasMore()).isTrue();

        ReconciliationReportQuery nextQuery = new ReconciliationReportQuery(query.registeredFrom(),
                query.registeredTo(), query.businessDay(), query.channelId(), query.status(), query.differenceCode(),
                query.registeredAtCutoff(),
                firstPage.nextCreatedAt(), firstPage.nextImportId(), 1);
        var secondPage = mapper.findPage(nextQuery);
        assertThat(secondPage.items()).singleElement().satisfies(batch -> {
            assertThat(batch.importId()).isEqualTo(secondId);
            assertThat(batch.batchId()).isEqualTo("second");
        });
        assertThat(secondPage.hasMore()).isFalse();

        var categories = mapper.findDifferenceCategories(java.util.List.of(firstId));
        assertThat(categories).extracting(ReconciliationReportMapper.DifferenceCategory::recordType,
                ReconciliationReportMapper.DifferenceCategory::differenceCode,
                ReconciliationReportMapper.DifferenceCategory::count)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("PROVIDER_BILL", "AMOUNT_MISMATCH", 1L),
                        org.assertj.core.groups.Tuple.tuple("ACCOUNT_JOURNAL", "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION", 1L));
    }

    private static void insertImport(JdbcTemplate jdbc, UUID importId, String channelId, String batchId,
            String status, LocalDate businessDay, Instant createdAt) {
        jdbc.update("INSERT INTO reconciliation_import (import_id, channel_id, batch_id, object_ref, object_sha256, "
                        + "row_count, status, create_time, update_time, matched_count, difference_count, rule_version, "
                        + "business_day, range_from, range_to) "
                        + "VALUES (?, ?, ?, 'opaque', ?, 2, ?, ?, ?, 1, 1, 'rule-v1', ?, ?, ?)",
                importId.toString(), channelId, batchId, importId.toString().replace("-", "").repeat(2), status,
                Timestamp.from(createdAt),
                Timestamp.from(createdAt), java.sql.Date.valueOf(businessDay), Timestamp.from(createdAt.minusSeconds(3600)),
                Timestamp.from(createdAt));
    }

    private static void insertBillDifference(JdbcTemplate jdbc, UUID importId, String differenceCode, Instant createdAt) {
        jdbc.update("INSERT INTO reconciliation_match (match_id, import_id, record_index, business_type, "
                        + "match_status, difference_code, create_time) VALUES (?, ?, 1, '交易', 'DIFFERENCE', ?, ?)",
                UUID.randomUUID().toString(), importId.toString(), differenceCode, Timestamp.from(createdAt));
    }

    private static void insertSourceDifference(JdbcTemplate jdbc, UUID importId, String recordType,
            String differenceCode, Instant createdAt) {
        jdbc.update("INSERT INTO reconciliation_source_difference (difference_id, import_id, difference_code, "
                        + "operation_id, record_type, account_id, currency, create_time) VALUES (?, ?, ?, ?, ?, ?, 'CNY', ?)",
                UUID.randomUUID().toString(), importId.toString(), differenceCode, UUID.randomUUID().toString(),
                recordType, UUID.randomUUID().toString(), Timestamp.from(createdAt));
    }
}
