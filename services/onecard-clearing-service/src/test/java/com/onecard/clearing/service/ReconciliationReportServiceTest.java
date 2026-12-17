package com.onecard.clearing.service;

import com.onecard.clearing.dto.ReconciliationReportQuery;
import com.onecard.clearing.mapper.ReconciliationReportMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReconciliationReportServiceTest {

    @Test
    void combinesBillAndSourceDifferenceCategoriesInBatchSummary() {
        ReconciliationReportMapper mapper = mock(ReconciliationReportMapper.class);
        UUID importId = UUID.randomUUID();
        Instant registeredAt = Instant.parse("2026-12-17T01:00:00Z");
        LocalDate businessDay = LocalDate.parse("2026-12-16");
        var batch = new ReconciliationReportMapper.ReportBatch(importId, "ALIPAY_DEV", "batch-1",
                "MANUAL_REVIEW", registeredAt, businessDay, registeredAt.minusSeconds(3600), registeredAt,
                4, 2, 1);
        when(mapper.findPage(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new ReconciliationReportMapper.ReportPage(List.of(batch), null, null, false));
        when(mapper.findDifferenceCategories(List.of(importId))).thenReturn(List.of(
                new ReconciliationReportMapper.DifferenceCategory(importId, "PROVIDER_BILL", "AMOUNT_MISMATCH", 1),
                new ReconciliationReportMapper.DifferenceCategory(importId, "ACCOUNT_JOURNAL", "JOURNAL_MISSING", 2),
                new ReconciliationReportMapper.DifferenceCategory(importId, "TRANSACTION", "TRANSACTION_MISSING", 1)));

        Instant registeredAtCutoff = Instant.parse("2026-12-17T02:00:00Z");
        ReconciliationReportService service = new ReconciliationReportService(mapper,
                Clock.fixed(registeredAtCutoff, ZoneOffset.UTC));
        var page = service.page(new ReconciliationReportQuery(
                null, null, businessDay, null, null, null, null, null, null, 20));

        assertThat(page.items()).singleElement().satisfies(result -> {
            assertThat(result.importId()).isEqualTo(importId);
            assertThat(result.businessDay()).isEqualTo(businessDay);
            assertThat(result.sourceRangeFrom()).isEqualTo(registeredAt.minusSeconds(3600));
            assertThat(result.sourceRangeTo()).isEqualTo(registeredAt);
            assertThat(result.sourceDifferenceCount()).isEqualTo(3);
            assertThat(result.differenceCategories()).hasSize(3);
        });
        assertThat(page.registeredAtCutoff()).isEqualTo(registeredAtCutoff);
        ArgumentCaptor<ReconciliationReportQuery> query = ArgumentCaptor.forClass(ReconciliationReportQuery.class);
        verify(mapper).findPage(query.capture());
        assertThat(query.getValue().businessDay()).isEqualTo(businessDay);
        assertThat(query.getValue().registeredAtCutoff()).isEqualTo(registeredAtCutoff);
    }

    @Test
    void rejectsPartialCursorAndNonIncreasingRegisteredTimeRange() {
        ReconciliationReportMapper mapper = mock(ReconciliationReportMapper.class);
        ReconciliationReportService service = new ReconciliationReportService(mapper);

        assertThatThrownBy(() -> service.page(new ReconciliationReportQuery(null, null, null, null, null, null,
                null, Instant.EPOCH, null, 20)))
                .hasMessageContaining("cursor");
        assertThatThrownBy(() -> service.page(new ReconciliationReportQuery(Instant.EPOCH, Instant.EPOCH,
                null, null, null, null, null, null, null, 20)))
                .hasMessageContaining("time range");
        verifyNoInteractions(mapper);
    }
}
