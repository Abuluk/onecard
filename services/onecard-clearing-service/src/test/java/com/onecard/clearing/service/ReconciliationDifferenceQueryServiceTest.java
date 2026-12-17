package com.onecard.clearing.service;

import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.mapper.ReconciliationDifferenceQueryMapper;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReconciliationDifferenceQueryServiceTest {

    @Test
    void pagesPersistedSourceDifferencesByStableCursor() {
        ReconciliationImportMapper imports = mock(ReconciliationImportMapper.class);
        ReconciliationDifferenceQueryMapper differences = mock(ReconciliationDifferenceQueryMapper.class);
        UUID importId = UUID.randomUUID();
        UUID cursor = UUID.randomUUID();
        var sourcePage = new ReconciliationDifferenceQueryMapper.DifferencePage(List.of(), null, null, false);
        when(imports.findById(importId)).thenReturn(new ReconciliationImport(importId, "ALIPAY_DEV", "batch",
                "vault://batch", "a".repeat(64), 1, "rule-v1", "MANUAL_REVIEW", 0, 1,
                java.time.LocalDate.of(1970, 1, 1), Instant.EPOCH, Instant.EPOCH.plusSeconds(60), null, null, 0,
                Instant.EPOCH));
        when(differences.findPage(importId, cursor, "ACCOUNT_JOURNAL", 25)).thenReturn(sourcePage);

        var result = new ReconciliationDifferenceQueryService(imports, differences)
                .page(importId, cursor, "ACCOUNT_JOURNAL", 25);

        assertThat(result.items()).isEmpty();
        assertThat(result.hasMore()).isFalse();
        verify(differences).findPage(importId, cursor, "ACCOUNT_JOURNAL", 25);
    }

    @Test
    void rejectsQueriesForUnknownImports() {
        ReconciliationImportMapper imports = mock(ReconciliationImportMapper.class);
        ReconciliationDifferenceQueryMapper differences = mock(ReconciliationDifferenceQueryMapper.class);
        UUID importId = UUID.randomUUID();
        when(imports.findById(importId)).thenReturn(null);

        assertThatThrownBy(() -> new ReconciliationDifferenceQueryService(imports, differences)
                .page(importId, null, null, 25))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).getCode()).isEqualTo("NOT_FOUND"));
    }

    @Test
    void rejectsPartialDifferenceCursor() {
        ReconciliationImportMapper imports = mock(ReconciliationImportMapper.class);
        ReconciliationDifferenceQueryMapper differences = mock(ReconciliationDifferenceQueryMapper.class);
        UUID importId = UUID.randomUUID();

        assertThatThrownBy(() -> new ReconciliationDifferenceQueryService(imports, differences)
                .page(importId, UUID.randomUUID(), null, 25))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).getCode()).isEqualTo("VALIDATION_ERROR"));
        verifyNoInteractions(imports, differences);
    }
}
