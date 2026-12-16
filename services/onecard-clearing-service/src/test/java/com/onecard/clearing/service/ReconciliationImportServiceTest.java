package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.clearing.config.ClearingMetricsConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.test.context.ActiveProfiles;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ReconciliationImportServiceTest {
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");
    @Autowired private ReconciliationImportService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReconciliationImportMapper imports;
    @Autowired private ClearingMetricsConfiguration reconciliationMetrics;

    @Test
    void registersIdenticalBatchIdempotentlyAndRejectsIdentityConflict() {
        int initialCount = jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import", Integer.class);
        String batchId = "batch-" + java.util.UUID.randomUUID();
        ReconciliationImportDTO request = new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 12, FROM, TO);

        var first = service.register(request);
        var retry = service.register(request);

        assertThat(retry.importId()).isEqualTo(first.importId());
        assertThat(retry.ruleVersion()).isEqualTo("alipay-reconciliation-v1");
        assertThat(first.status()).isEqualTo("REGISTERED");
        assertThat(first.from()).isEqualTo(FROM);
        assertThat(first.to()).isEqualTo(TO);
        assertThat(jdbc.queryForObject("SELECT rule_version FROM reconciliation_import WHERE import_id = ?",
                String.class, first.importId().toString())).isEqualTo("alipay-reconciliation-v1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import", Integer.class))
                .isEqualTo(initialCount + 1);
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/changed", "b".repeat(64), 12, FROM, TO)))
                .isInstanceOf(com.onecard.common.exception.BizException.class);
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 12, FROM.plusSeconds(1), TO)))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("conflicts");
    }

    @Test
    void pendingImportMetricReturnsToZeroAfterReconciliationCompletes() {
        String batchId = "metric-" + java.util.UUID.randomUUID();
        ReconciliationImportDTO request = new ReconciliationImportDTO("ALIPAY_PRECREATE_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 1, FROM, TO);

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
                "vault://dev/unsupported", "c".repeat(64), 0, FROM, TO)))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("Only Alipay");
    }

    @Test
    void rejectsInvalidOrUnboundedSourceRangesBeforePersisting() {
        String batchId = "invalid-range-" + java.util.UUID.randomUUID();

        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 0, TO, FROM)))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("range");
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", batchId,
                "vault://dev/alipay/" + batchId, sha256(batchId), 0, FROM, FROM.plusSeconds(3 * 86400L))))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("two days");
        assertThat(imports.findByBatch("ALIPAY_DEV", batchId)).isNull();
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
