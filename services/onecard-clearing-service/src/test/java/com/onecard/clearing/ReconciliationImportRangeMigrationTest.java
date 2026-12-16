package com.onecard.clearing;

import com.onecard.clearing.mapper.ReconciliationSourceDifferenceMapper;
import com.onecard.clearing.mapper.ReconciliationDifferenceQueryMapper;
import com.onecard.clearing.mapper.ReconciliationSourceSnapshotMapper;
import com.onecard.clearing.service.TransactionAccountReconciliationMatcher.Difference;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class ReconciliationImportRangeMigrationTest {

    @Test
    void addsRangeAndSourceSnapshotStorageWithoutChangingExistingImportEvidence() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:clearing_range_migration_" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .schemas("PUBLIC").defaultSchema("PUBLIC").target(MigrationVersion.fromVersion("3"))
                .load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String importId = UUID.randomUUID().toString();
        Instant createdAt = Instant.parse("2026-12-10T12:00:00Z");
        jdbc.update("INSERT INTO reconciliation_import (import_id, channel_id, batch_id, object_ref, object_sha256, "
                        + "row_count, status, create_time, update_time, matched_count, difference_count, rule_version) "
                        + "VALUES (?, 'ALIPAY_DEV', 'existing-batch', 'vault://existing', ?, 2, 'MATCHED', ?, ?, "
                        + "1, 1, 'alipay-reconciliation-v1')",
                importId, "a".repeat(64), Timestamp.from(createdAt), Timestamp.from(createdAt));
        jdbc.update("INSERT INTO reconciliation_match (match_id, import_id, record_index, business_type, "
                        + "merchant_order_no, provider_amount, match_status, difference_code, create_time) "
                        + "VALUES (?, ?, 1, '交易', 'existing-order', 1.00, 'DIFFERENCE', 'AMOUNT_MISMATCH', ?)",
                UUID.randomUUID().toString(), importId, Timestamp.from(createdAt));

        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .schemas("PUBLIC").defaultSchema("PUBLIC").target(MigrationVersion.fromVersion("6")).load().migrate();

        UUID legacyJournalId = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_source_difference (difference_id, import_id, difference_code, "
                        + "operation_id, record_type, account_id, transaction_journal_id, account_journal_id, "
                        + "transaction_amount, account_amount, currency, create_time) "
                        + "VALUES (?, ?, 'ACCOUNT_JOURNAL_WITHOUT_TRANSACTION', 'legacy-operation', 'DEBIT', ?, ?, ?, "
                        + "1.00, 1.00, 'CNY', ?)",
                UUID.randomUUID().toString(), importId, UUID.randomUUID().toString(), legacyJournalId.toString(),
                legacyJournalId.toString(), Timestamp.from(createdAt));

        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .schemas("PUBLIC").defaultSchema("PUBLIC").load().migrate();

        assertThat(jdbc.queryForObject("SELECT status FROM reconciliation_import WHERE import_id = ?",
                String.class, importId)).isEqualTo("MATCHED");
        assertThat(jdbc.queryForObject("SELECT object_sha256 FROM reconciliation_import WHERE import_id = ?",
                String.class, importId)).isEqualTo("a".repeat(64));
        assertThat(jdbc.queryForObject("SELECT rule_version FROM reconciliation_import WHERE import_id = ?",
                String.class, importId)).isEqualTo("alipay-reconciliation-v1");
        assertThat(jdbc.queryForObject("SELECT range_from FROM reconciliation_import WHERE import_id = ?",
                Timestamp.class, importId)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_match WHERE import_id = ?",
                Integer.class, importId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT account_operation_id FROM reconciliation_match WHERE import_id = ?",
                String.class, importId)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_source_snapshot WHERE import_id = ?",
                Integer.class, importId)).isZero();
        assertThat(jdbc.queryForObject("SELECT source_journal_id FROM reconciliation_source_difference "
                        + "WHERE import_id = ? AND operation_id = 'legacy-operation'", String.class, importId))
                .isEqualTo(legacyJournalId.toString());
        assertThat(jdbc.queryForObject("SELECT source_amount FROM reconciliation_source_difference "
                        + "WHERE import_id = ? AND operation_id = 'legacy-operation'", BigDecimal.class, importId))
                .isEqualByComparingTo("1.00");

        UUID reconciliationId = UUID.fromString(importId);
        UUID accountId = UUID.randomUUID();
        UUID journalId = UUID.randomUUID();
        ReconciliationSourceSnapshotMapper snapshots = new ReconciliationSourceSnapshotMapper(jdbc);
        snapshots.insert(reconciliationId, "TRANSACTION", createdAt, createdAt, true, 1, "b".repeat(64), createdAt);
        assertThat(snapshots.countByImportAndSource(reconciliationId, "TRANSACTION")).isEqualTo(1);

        ReconciliationSourceDifferenceMapper differences = new ReconciliationSourceDifferenceMapper(jdbc);
        differences.insertAll(reconciliationId, java.util.List.of(new Difference(null, "operation-1",
                "ACCOUNT_JOURNAL", accountId, null, journalId, null, new BigDecimal("1.00"), "CNY",
                "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION", null, null, null, null)), createdAt);

        assertThat(differences.findByImport(reconciliationId)).filteredOn(row -> "operation-1".equals(row.operationId()))
                .singleElement().satisfies(row -> {
                    assertThat(row.differenceId()).isNotNull();
                    assertThat(row.recordType()).isEqualTo("ACCOUNT_JOURNAL");
                    assertThat(row.accountId()).isEqualTo(accountId);
                    assertThat(row.accountJournalId()).isEqualTo(journalId);
                    assertThat(row.differenceCode()).isEqualTo("ACCOUNT_JOURNAL_WITHOUT_TRANSACTION");
                });

        ReconciliationDifferenceQueryMapper unifiedDifferences = new ReconciliationDifferenceQueryMapper(jdbc);
        var unifiedFirstPage = unifiedDifferences.findPage(reconciliationId, null, null, 1);
        assertThat(unifiedFirstPage.items()).hasSize(1);
        assertThat(unifiedFirstPage.hasMore()).isTrue();
        var unifiedSecondPage = unifiedDifferences.findPage(reconciliationId, unifiedFirstPage.nextDifferenceId(),
                unifiedFirstPage.nextRecordType(), 1);
        assertThat(unifiedSecondPage.items()).hasSize(1);
        assertThat(unifiedSecondPage.hasMore()).isTrue();
        var unifiedLastPage = unifiedDifferences.findPage(reconciliationId, unifiedSecondPage.nextDifferenceId(),
                unifiedSecondPage.nextRecordType(), 1);
        assertThat(unifiedLastPage.items()).hasSize(1);
        assertThat(unifiedLastPage.hasMore()).isFalse();
        assertThat(java.util.stream.Stream.of(unifiedFirstPage, unifiedSecondPage, unifiedLastPage)
                .flatMap(page -> page.items().stream())
                .map(ReconciliationDifferenceQueryMapper.DifferenceRow::recordType).toList())
                .containsExactlyInAnyOrder("DEBIT", "ACCOUNT_JOURNAL", "PROVIDER_BILL");
    }
}
