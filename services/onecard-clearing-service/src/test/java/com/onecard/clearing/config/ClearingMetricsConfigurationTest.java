package com.onecard.clearing.config;

import com.onecard.clearing.mapper.ReconciliationImportMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClearingMetricsConfigurationTest {

    @Test
    void metricScrapeReadsCachedValuesWithoutQueryingTheDatabase() {
        ReconciliationImportMapper imports = mock(ReconciliationImportMapper.class);
        var configuration = new ClearingMetricsConfiguration(imports, false, Clock.systemUTC());
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        configuration.bindTo(registry);

        assertThat(registry.get("onecard_clearing_reconciliation_pending_imports").gauge().value()).isZero();
        assertThat(registry.get("onecard_clearing_reconciliation_metrics_refresh_enabled").gauge().value()).isZero();
        verifyNoInteractions(imports);
    }

    @Test
    void scheduledRefreshUpdatesPendingCountAndLastSuccessTime() {
        ReconciliationImportMapper imports = mock(ReconciliationImportMapper.class);
        when(imports.countPendingReconciliation()).thenReturn(3);
        Instant refreshedAt = Instant.parse("2026-12-17T05:00:00Z");
        var configuration = new ClearingMetricsConfiguration(imports, true,
                Clock.fixed(refreshedAt, ZoneOffset.UTC));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        configuration.bindTo(registry);

        configuration.refreshPendingReconciliation();

        assertThat(registry.get("onecard_clearing_reconciliation_pending_imports").gauge().value()).isEqualTo(3);
        assertThat(registry.get("onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds")
                .gauge().value()).isEqualTo(refreshedAt.getEpochSecond());
        verify(imports).countPendingReconciliation();
    }

    @Test
    void failedRefreshKeepsTheLastGoodCountAndMarksItStale() {
        ReconciliationImportMapper imports = mock(ReconciliationImportMapper.class);
        when(imports.countPendingReconciliation()).thenReturn(2)
                .thenThrow(new DataAccessResourceFailureException("database is unavailable"));
        Instant refreshedAt = Instant.parse("2026-12-17T05:00:00Z");
        var configuration = new ClearingMetricsConfiguration(imports, true,
                Clock.fixed(refreshedAt, ZoneOffset.UTC));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        configuration.bindTo(registry);

        configuration.refreshPendingReconciliation();
        configuration.refreshPendingReconciliation();

        Gauge pending = registry.get("onecard_clearing_reconciliation_pending_imports").gauge();
        Gauge lastSuccess = registry.get("onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds")
                .gauge();
        assertThat(pending.value()).isEqualTo(2);
        assertThat(lastSuccess.value()).isEqualTo(refreshedAt.getEpochSecond());
        verify(imports, org.mockito.Mockito.times(2)).countPendingReconciliation();
    }
}
