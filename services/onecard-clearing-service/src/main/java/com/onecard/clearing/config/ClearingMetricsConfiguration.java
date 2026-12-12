package com.onecard.clearing.config;

import com.onecard.clearing.mapper.ReconciliationImportMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

@Component
public class ClearingMetricsConfiguration implements MeterBinder {
    private final ReconciliationImportMapper imports;

    public ClearingMetricsConfiguration(ReconciliationImportMapper imports) {
        this.imports = imports;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("onecard_clearing_reconciliation_pending_imports", imports,
                        ReconciliationImportMapper::countPendingReconciliation)
                .description("Registered, empty-template and manual-review reconciliation imports")
                .tag("application", "onecard-clearing-service")
                .register(registry);
    }
}
