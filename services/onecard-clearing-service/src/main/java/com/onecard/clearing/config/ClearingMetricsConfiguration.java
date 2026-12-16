package com.onecard.clearing.config;

import com.onecard.clearing.mapper.ReconciliationImportMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ClearingMetricsConfiguration implements MeterBinder {
    private static final Logger log = LoggerFactory.getLogger(ClearingMetricsConfiguration.class);
    private static final String APPLICATION = "onecard-clearing-service";
    private final ReconciliationImportMapper imports;
    private final boolean refreshEnabled;
    private final Clock clock;
    private final AtomicInteger pendingImports = new AtomicInteger();
    private final AtomicLong lastSuccessfulRefresh = new AtomicLong();

    @Autowired
    public ClearingMetricsConfiguration(ReconciliationImportMapper imports,
            @Value("${onecard.clearing.metrics.refresh-enabled:false}") boolean refreshEnabled) {
        this(imports, refreshEnabled, Clock.systemUTC());
    }

    ClearingMetricsConfiguration(ReconciliationImportMapper imports, boolean refreshEnabled, Clock clock) {
        this.imports = imports;
        this.refreshEnabled = refreshEnabled;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("onecard_clearing_reconciliation_pending_imports", pendingImports,
                        AtomicInteger::doubleValue)
                .description("Registered, empty-template and manual-review reconciliation imports")
                .tag("application", APPLICATION)
                .register(registry);
        Gauge.builder("onecard_clearing_reconciliation_metrics_refresh_enabled", this,
                        metrics -> metrics.refreshEnabled ? 1 : 0)
                .description("Whether pending reconciliation metrics are refreshed from the database")
                .tag("application", APPLICATION)
                .register(registry);
        Gauge.builder("onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds",
                        lastSuccessfulRefresh, AtomicLong::doubleValue)
                .description("Unix timestamp of the last successful pending reconciliation metric refresh")
                .tag("application", APPLICATION)
                .register(registry);
    }

    @Scheduled(fixedDelay = 15_000)
    public void refreshPendingReconciliation() {
        if (!refreshEnabled) return;
        try {
            pendingImports.set(imports.countPendingReconciliation());
            lastSuccessfulRefresh.set(clock.instant().getEpochSecond());
        } catch (DataAccessException failure) {
            log.warn("Failed to refresh pending reconciliation metrics, keeping the last successful value. errorType={}",
                    failure.getClass().getSimpleName());
        }
    }
}
