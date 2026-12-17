package com.onecard.clearing.service;

import com.onecard.clearing.dto.ReconciliationReportQuery;
import com.onecard.clearing.mapper.ReconciliationReportMapper;
import com.onecard.clearing.vo.ReconciliationDifferenceCategoryVO;
import com.onecard.clearing.vo.ReconciliationReportBatchVO;
import com.onecard.common.exception.BizException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationReportService {
    private final ReconciliationReportMapper reports;
    private final Clock clock;

    @Autowired
    public ReconciliationReportService(ReconciliationReportMapper reports) {
        this(reports, Clock.systemUTC());
    }

    ReconciliationReportService(ReconciliationReportMapper reports, Clock clock) {
        this.reports = reports;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ReportPage page(ReconciliationReportQuery query) {
        if ((query.afterCreatedAt() == null) != (query.afterImportId() == null)) {
            throw new BizException("VALIDATION_ERROR", "Report cursor timestamp and import id must be provided together");
        }
        if ((query.afterCreatedAt() == null) != (query.registeredAtCutoff() == null)) {
            throw new BizException("VALIDATION_ERROR", "Report cursor and registered-at cutoff must be provided together");
        }
        if (query.registeredFrom() != null && query.registeredTo() != null
                && !query.registeredFrom().truncatedTo(ChronoUnit.MICROS)
                        .isBefore(query.registeredTo().truncatedTo(ChronoUnit.MICROS))) {
            throw new BizException("VALIDATION_ERROR", "Registered time range must be positive");
        }
        Instant registeredAtCutoff = (query.registeredAtCutoff() == null ? clock.instant() : query.registeredAtCutoff())
                .truncatedTo(ChronoUnit.MICROS);
        ReconciliationReportQuery pageQuery = new ReconciliationReportQuery(query.registeredFrom(),
                query.registeredTo(), query.businessDay(), query.channelId(), query.status(), query.differenceCode(), registeredAtCutoff,
                query.afterCreatedAt(), query.afterImportId(), query.limit());
        var page = reports.findPage(pageQuery);
        List<UUID> importIds = page.items().stream().map(ReconciliationReportMapper.ReportBatch::importId).toList();
        Map<UUID, List<ReconciliationDifferenceCategoryVO>> categoriesByImport = new HashMap<>();
        for (ReconciliationReportMapper.DifferenceCategory category : reports.findDifferenceCategories(importIds)) {
            categoriesByImport.computeIfAbsent(category.importId(), ignored -> new java.util.ArrayList<>())
                    .add(new ReconciliationDifferenceCategoryVO(category.recordType(), category.differenceCode(),
                            category.count()));
        }
        List<ReconciliationReportBatchVO> items = page.items().stream().map(batch -> {
            List<ReconciliationDifferenceCategoryVO> categories = categoriesByImport.getOrDefault(batch.importId(), List.of());
            long sourceDifferenceCount = categories.stream()
                    .filter(category -> !"PROVIDER_BILL".equals(category.recordType()))
                    .mapToLong(ReconciliationDifferenceCategoryVO::count).sum();
            return new ReconciliationReportBatchVO(batch.importId(), batch.channelId(), batch.batchId(), batch.status(),
                    batch.createdAt(), batch.businessDay(), batch.rangeFrom(), batch.rangeTo(), batch.rowCount(), batch.matchedCount(),
                    batch.billDifferenceCount(), sourceDifferenceCount, categories);
        }).toList();
        return new ReportPage(items, registeredAtCutoff, page.nextCreatedAt(), page.nextImportId(), page.hasMore());
    }

    public record ReportPage(List<ReconciliationReportBatchVO> items, Instant registeredAtCutoff,
            Instant nextCreatedAt, UUID nextImportId, boolean hasMore) {
        public ReportPage {
            items = List.copyOf(items);
        }
    }
}
