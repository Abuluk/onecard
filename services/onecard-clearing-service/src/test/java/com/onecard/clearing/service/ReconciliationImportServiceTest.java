package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.clearing.dto.ReconciliationDifferenceApprovalDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceReviewDTO;
import com.onecard.clearing.entity.ReconciliationDifferenceReview;
import com.onecard.clearing.config.ClearingMetricsConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.test.context.ActiveProfiles;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ReconciliationImportServiceTest {
    private static final LocalDate BUSINESS_DAY = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1);
    @Autowired private ReconciliationImportService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReconciliationImportMapper imports;
    @Autowired private ReconciliationDifferenceReviewService reviews;
    @Autowired private ClearingMetricsConfiguration reconciliationMetrics;

    @Test
    void registersIdenticalBatchIdempotentlyAndRejectsIdentityConflict() {
        int initialCount = jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import", Integer.class);
        String batchId = "batch-" + java.util.UUID.randomUUID();
        ReconciliationImportDTO request = new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 12, BUSINESS_DAY, null, null);

        var first = service.register(request);
        var retry = service.register(request);

        assertThat(retry.importId()).isEqualTo(first.importId());
        assertThat(retry.ruleVersion()).isEqualTo("alipay-reconciliation-v1");
        assertThat(first.status()).isEqualTo("REGISTERED");
        assertThat(first.businessDay()).isEqualTo(BUSINESS_DAY);
        assertThat(first.from()).isEqualTo(ClearingBusinessDay.from(BUSINESS_DAY));
        assertThat(first.to()).isEqualTo(ClearingBusinessDay.to(BUSINESS_DAY));
        assertThat(jdbc.queryForObject("SELECT rule_version FROM reconciliation_import WHERE import_id = ?",
                String.class, first.importId().toString())).isEqualTo("alipay-reconciliation-v1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import", Integer.class))
                .isEqualTo(initialCount + 1);
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/changed", "b".repeat(64), 12, BUSINESS_DAY, null, null)))
                .isInstanceOf(com.onecard.common.exception.BizException.class);
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 12, BUSINESS_DAY.plusDays(1), null, null)))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("conflicts");
    }

    @Test
    void pendingImportMetricReturnsToZeroAfterReconciliationCompletes() {
        String batchId = "metric-" + java.util.UUID.randomUUID();
        ReconciliationImportDTO request = new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 1, BUSINESS_DAY, null, null);

        var registration = service.register(request);
        reconciliationMetrics.refreshPendingReconciliation();
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        reconciliationMetrics.bindTo(registry);
        Gauge pending = registry.get("onecard_clearing_reconciliation_pending_imports")
                .tag("application", "onecard-clearing-service").gauge();
        double previous = pending.value();
        assertThat(previous).isEqualTo((double) jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import "
                + "WHERE status IN ('REGISTERED', 'MANUAL_REVIEW', 'EMPTY_TEMPLATE')", Integer.class));

        imports.updateProcessingResult(registration.importId(), "MATCHED", 1, 0, java.time.Instant.now());
        reconciliationMetrics.refreshPendingReconciliation();

        assertThat(pending.value()).isEqualTo(previous - 1);
    }

    @Test
    void rejectsReconciliationImportsForChannelsOutsideAlipayScope() {
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("WECHATPAY_DEV", "batch-unsupported",
                "vault://dev/unsupported", "c".repeat(64), 0, BUSINESS_DAY, null, null)))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("Only Alipay");
    }

    @Test
    void requiresAReasonAndAnUnchangedTerminalImportForSourceRechecks() {
        String batchId = "recheck-" + java.util.UUID.randomUUID();
        String digest = sha256(batchId);
        var original = service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, digest, 1, BUSINESS_DAY, null, null));
        imports.updateProcessingResult(original.importId(), "MATCHED", 1, 0, Instant.now());

        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", "normal-retry-" + batchId,
                original.objectRef(), digest, 1, BUSINESS_DAY, null, null)))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("rechecked");
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", "missing-reason-" + batchId,
                original.objectRef(), digest, 1, BUSINESS_DAY, original.importId(), " ")))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("explanation");

        var recheck = service.register(new ReconciliationImportDTO("ALIPAY_DEV", "recheck-1-" + batchId,
                original.objectRef(), digest, 1, BUSINESS_DAY, original.importId(), "Late journal arrived"));

        assertThat(recheck.importId()).isNotEqualTo(original.importId());
        assertThat(recheck.recheckOfImportId()).isEqualTo(original.importId());
        assertThat(recheck.recheckReason()).isEqualTo("Late journal arrived");
        assertThat(recheck.importRevision()).isEqualTo(1);
        assertThat(imports.findById(original.importId()).status()).isEqualTo("MATCHED");
        assertThat(service.register(new ReconciliationImportDTO("ALIPAY_DEV", "recheck-1-" + batchId,
                original.objectRef(), digest, 1, BUSINESS_DAY, original.importId(), "Late journal arrived")))
                .isEqualTo(recheck);
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", "recheck-2-" + batchId,
                original.objectRef(), digest, 1, BUSINESS_DAY, original.importId(), "Another late journal")))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("unchanged terminal");

        imports.updateProcessingResult(recheck.importId(), "MATCHED", 1, 0, Instant.now());
        var secondRecheck = service.register(new ReconciliationImportDTO("ALIPAY_DEV", "recheck-2-" + batchId,
                original.objectRef(), digest, 1, BUSINESS_DAY, recheck.importId(), "Another late journal"));
        assertThat(secondRecheck.recheckOfImportId()).isEqualTo(recheck.importId());
        assertThat(secondRecheck.importRevision()).isEqualTo(2);
    }

    @Test
    void rejectsSourceRechecksAfterTheSeventyTwoHourWindow() {
        LocalDate expiredDay = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(5);
        String batchId = "expired-" + java.util.UUID.randomUUID();
        var original = service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 1, expiredDay, null, null));
        imports.updateProcessingResult(original.importId(), "MANUAL_REVIEW", 0, 1, Instant.now());

        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", "expired-recheck-" + batchId,
                original.objectRef(), original.objectSha256(), 1, expiredDay, original.importId(), "Late source")))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("72-hour");
    }

    @Test
    void migratesLegacyImportsToShanghaiBusinessDaysAndRechecksUnderOneIdentity() {
        org.h2.jdbcx.JdbcDataSource legacyDataSource = new org.h2.jdbcx.JdbcDataSource();
        legacyDataSource.setURL("jdbc:h2:mem:clearing_legacy_day_" + java.util.UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        legacyDataSource.setUser("sa");
        org.flywaydb.core.Flyway.configure().dataSource(legacyDataSource).locations("classpath:db/migration")
                .schemas("PUBLIC").defaultSchema("PUBLIC")
                .target(org.flywaydb.core.api.MigrationVersion.fromVersion("9")).load().migrate();
        JdbcTemplate legacyJdbc = new JdbcTemplate(legacyDataSource);
        String legacyImportId = java.util.UUID.randomUUID().toString();
        Instant legacyFrom = Instant.parse("2026-12-11T16:00:00Z");
        legacyJdbc.update("INSERT INTO reconciliation_import (import_id, channel_id, batch_id, object_ref, object_sha256, "
                        + "row_count, rule_version, status, range_from, range_to, create_time, update_time) "
                        + "VALUES (?, 'ALIPAY_DEV', ?, 'legacy-source', ?, 0, 'legacy-rule', 'MATCHED', ?, ?, ?, ?)",
                legacyImportId, "legacy-day-" + legacyImportId, sha256(legacyImportId),
                java.sql.Timestamp.from(legacyFrom), java.sql.Timestamp.from(legacyFrom.plusSeconds(86400)),
                java.sql.Timestamp.from(legacyFrom), java.sql.Timestamp.from(legacyFrom));
        org.flywaydb.core.Flyway.configure()
                .dataSource(legacyDataSource)
                .locations("classpath:db/migration")
                .schemas("PUBLIC")
                .defaultSchema("PUBLIC")
                .load()
                .migrate();

        assertThat(legacyJdbc.queryForObject("SELECT business_day FROM reconciliation_import WHERE import_id = ?",
                java.sql.Date.class, legacyImportId)).isNull();
        assertThat(legacyJdbc.queryForObject("SELECT range_from FROM reconciliation_import WHERE import_id = ?",
                java.sql.Timestamp.class, legacyImportId).toInstant()).isEqualTo(legacyFrom);
    }

    @Test
    void recordsReviewerAndIndependentApproverWithIdempotentAudit() {
        String batchId = "review-" + java.util.UUID.randomUUID();
        var reconciliation = service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 1, BUSINESS_DAY, null, null));
        imports.updateProcessingResult(reconciliation.importId(), "MANUAL_REVIEW", 0, 1, Instant.now());
        java.util.UUID differenceId = java.util.UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_source_difference (difference_id, import_id, difference_code, "
                        + "operation_id, record_type, account_id, currency, create_time) "
                        + "VALUES (?, ?, 'ACCOUNT_JOURNAL_MISSING', ?, 'ACCOUNT_JOURNAL', ?, 'CNY', ?)",
                differenceId.toString(), reconciliation.importId().toString(), "late-operation-" + differenceId,
                java.util.UUID.randomUUID().toString(), java.sql.Timestamp.from(Instant.now()));

        var pending = reviews.recommend(reconciliation.importId(), differenceId, "ACCOUNT_JOURNAL",
                new ReconciliationDifferenceReviewDTO(
                        ReconciliationDifferenceReviewDTO.Disposition.ACCEPT_DIFFERENCE, "Late source documented"),
                "reviewer-1");
        assertThat(pending.status()).isEqualTo(ReconciliationDifferenceReview.Status.PENDING_APPROVAL);
        assertThat(reviews.recommend(reconciliation.importId(), differenceId, "ACCOUNT_JOURNAL",
                new ReconciliationDifferenceReviewDTO(
                        ReconciliationDifferenceReviewDTO.Disposition.ACCEPT_DIFFERENCE, "Late source documented"),
                "reviewer-1").reviewId()).isEqualTo(pending.reviewId());
        assertThatThrownBy(() -> reviews.decide(reconciliation.importId(), differenceId, "ACCOUNT_JOURNAL",
                new ReconciliationDifferenceApprovalDTO(ReconciliationDifferenceApprovalDTO.Decision.APPROVE,
                        "same user"), "reviewer-1"))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("different");

        var declined = reviews.decide(reconciliation.importId(), differenceId, "ACCOUNT_JOURNAL",
                new ReconciliationDifferenceApprovalDTO(ReconciliationDifferenceApprovalDTO.Decision.REJECT,
                        "additional journal evidence required"), "approver-2");
        assertThat(declined.status()).isEqualTo(ReconciliationDifferenceReview.Status.DECLINED);

        var nextRound = reviews.recommend(reconciliation.importId(), differenceId, "ACCOUNT_JOURNAL",
                new ReconciliationDifferenceReviewDTO(
                        ReconciliationDifferenceReviewDTO.Disposition.FOLLOW_UP, "Additional evidence attached"),
                "reviewer-2");
        assertThat(nextRound.reviewRound()).isEqualTo(2);
        var approved = reviews.decide(reconciliation.importId(), differenceId, "ACCOUNT_JOURNAL",
                new ReconciliationDifferenceApprovalDTO(ReconciliationDifferenceApprovalDTO.Decision.APPROVE,
                        "additional evidence independently checked"), "approver-3");
        assertThat(approved.status()).isEqualTo(ReconciliationDifferenceReview.Status.APPROVED);
        assertThat(approved.reviewRound()).isEqualTo(2);
        assertThat(approved.reviewerSubject()).isEqualTo("reviewer-2");
        assertThat(approved.approverSubject()).isEqualTo("approver-3");
        assertThat(reviews.decide(reconciliation.importId(), differenceId, "ACCOUNT_JOURNAL",
                new ReconciliationDifferenceApprovalDTO(ReconciliationDifferenceApprovalDTO.Decision.APPROVE,
                        "additional evidence independently checked"), "approver-3").reviewId()).isEqualTo(nextRound.reviewId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_difference_review WHERE import_id = ?",
                Integer.class, reconciliation.importId().toString())).isEqualTo(2);
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
