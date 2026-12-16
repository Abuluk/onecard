package com.onecard.clearing.service;

import com.onecard.clearing.mapper.ReconciliationSourceDifferenceMapper;
import com.onecard.clearing.mapper.ReconciliationSourceSnapshotMapper;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionAccountReconciliationServiceTest {
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");

    @Test
    void readsBothOwnedSourcesAndPersistsStableDifferences() throws Exception {
        ReconciliationSourceSnapshotReader reader = mock(ReconciliationSourceSnapshotReader.class);
        TransactionAccountReconciliationMatcher matcher = new TransactionAccountReconciliationMatcher();
        ReconciliationSourceDifferenceMapper differences = mock(ReconciliationSourceDifferenceMapper.class);
        ReconciliationSourceSnapshotMapper snapshots = mock(ReconciliationSourceSnapshotMapper.class);
        UUID importId = UUID.randomUUID();
        var transaction = new TransactionReconciliationSnapshotVO(TransactionReconciliationType.DEBIT,
                "missing-operation", UUID.randomUUID(), UUID.randomUUID(), new java.math.BigDecimal("1.00"),
                com.onecard.transaction.api.dto.TransactionCurrencyCode.CNY, "TEST", "ref", "COMPLETED", null,
                Instant.parse("2026-12-12T08:00:00Z"), Instant.parse("2026-12-12T08:01:00Z"),
                null, null, null, null, null, null);
        when(snapshots.countByImportAndSource(importId, "TRANSACTION")).thenReturn(0);
        when(snapshots.countByImportAndSource(importId, "ACCOUNT")).thenReturn(0);
        when(reader.transactions(FROM, TO)).thenReturn(new ReconciliationSourceSnapshotReader.SourceRead<>(
                List.of(transaction), Instant.parse("2026-12-13T00:00:00Z"), TO, true));
        when(reader.accountJournals(FROM, TO)).thenReturn(new ReconciliationSourceSnapshotReader.SourceRead<>(
                List.of(), Instant.parse("2026-12-13T00:00:00Z"), TO, true));
        when(differences.findByImport(importId)).thenReturn(List.of(
                new TransactionAccountReconciliationMatcher.Difference(UUID.randomUUID(), "missing-operation", "DEBIT",
                        transaction.accountId(), null, null, new java.math.BigDecimal("1.00"), null,
                        "CNY", "ACCOUNT_JOURNAL_MISSING", null, null, null, null)));

        JsonMapper json = JsonMapper.builder().build();
        var result = new TransactionAccountReconciliationService(reader, matcher, differences, snapshots, json,
                java.time.Clock.fixed(TO, java.time.ZoneOffset.UTC))
                .reconcile(importId, FROM, TO, List.of());

        assertThat(result).extracting(TransactionAccountReconciliationMatcher.Difference::differenceCode)
                .containsExactly("ACCOUNT_JOURNAL_MISSING");
        verify(differences).insertAll(any(), any(), any());
        verify(snapshots).insert(eq(importId), eq("TRANSACTION"), eq(TO), eq(TO), eq(true), eq(1),
                eq(digest(json, List.of(transaction))), eq(TO));
        verify(snapshots).insert(eq(importId), eq("ACCOUNT"), eq(TO), eq(TO), eq(true), eq(0),
                eq(digest(json, List.of())), eq(TO));
    }

    @Test
    void doesNotReadSourcesAgainWhenTheImportAlreadyHasPersistedDifferences() {
        ReconciliationSourceSnapshotReader reader = mock(ReconciliationSourceSnapshotReader.class);
        ReconciliationSourceDifferenceMapper differences = mock(ReconciliationSourceDifferenceMapper.class);
        ReconciliationSourceSnapshotMapper snapshots = mock(ReconciliationSourceSnapshotMapper.class);
        UUID importId = UUID.randomUUID();
        when(snapshots.countByImportAndSource(importId, "TRANSACTION")).thenReturn(1);
        when(snapshots.countByImportAndSource(importId, "ACCOUNT")).thenReturn(1);

        var result = new TransactionAccountReconciliationService(reader,
                new TransactionAccountReconciliationMatcher(), differences, snapshots,
                tools.jackson.databind.json.JsonMapper.builder().build()).reconcile(importId, FROM, TO, java.util.List.of());

        assertThat(result).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(reader);
        org.mockito.Mockito.verify(differences).findByImport(importId);
    }

    private static String digest(JsonMapper json, Object value) throws Exception {
        byte[] content = json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }
}
