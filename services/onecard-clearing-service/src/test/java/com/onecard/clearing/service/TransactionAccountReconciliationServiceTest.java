package com.onecard.clearing.service;

import com.onecard.clearing.mapper.ReconciliationSourceDifferenceMapper;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionAccountReconciliationServiceTest {
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");

    @Test
    void readsBothOwnedSourcesAndPersistsStableDifferences() {
        ReconciliationSourceSnapshotReader reader = mock(ReconciliationSourceSnapshotReader.class);
        TransactionAccountReconciliationMatcher matcher = new TransactionAccountReconciliationMatcher();
        ReconciliationSourceDifferenceMapper differences = mock(ReconciliationSourceDifferenceMapper.class);
        UUID importId = UUID.randomUUID();
        var transaction = new TransactionReconciliationSnapshotVO(TransactionReconciliationType.DEBIT,
                "missing-operation", UUID.randomUUID(), UUID.randomUUID(), new java.math.BigDecimal("1.00"),
                com.onecard.transaction.api.dto.TransactionCurrencyCode.CNY, "TEST", "ref", "COMPLETED", null,
                Instant.parse("2026-12-12T08:00:00Z"), Instant.parse("2026-12-12T08:01:00Z"),
                null, null, null, null, null);
        when(differences.countByImport(importId)).thenReturn(0);
        when(reader.transactions(FROM, TO)).thenReturn(new ReconciliationSourceSnapshotReader.SourceRead<>(
                List.of(transaction), Instant.parse("2026-12-13T00:00:00Z"), TO, true));
        when(reader.accountJournals(FROM, TO)).thenReturn(new ReconciliationSourceSnapshotReader.SourceRead<>(
                List.of(), Instant.parse("2026-12-13T00:00:00Z"), TO, true));

        var result = new TransactionAccountReconciliationService(reader, matcher, differences,
                java.time.Clock.fixed(TO, java.time.ZoneOffset.UTC)).reconcile(importId, FROM, TO);

        assertThat(result).extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("ACCOUNT_JOURNAL_MISSING");
        verify(differences).insertAll(any(), any(), any());
    }

    @Test
    void doesNotReadSourcesAgainWhenTheImportAlreadyHasPersistedDifferences() {
        ReconciliationSourceSnapshotReader reader = mock(ReconciliationSourceSnapshotReader.class);
        ReconciliationSourceDifferenceMapper differences = mock(ReconciliationSourceDifferenceMapper.class);
        UUID importId = UUID.randomUUID();
        when(differences.countByImport(importId)).thenReturn(1);

        var result = new TransactionAccountReconciliationService(reader,
                new TransactionAccountReconciliationMatcher(), differences).reconcile(importId, FROM, TO);

        assertThat(result).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(reader);
    }
}
