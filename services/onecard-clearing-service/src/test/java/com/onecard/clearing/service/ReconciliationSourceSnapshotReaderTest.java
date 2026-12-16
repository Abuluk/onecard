package com.onecard.clearing.service;

import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.account.api.dto.AccountJournalSnapshotVO;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReconciliationSourceSnapshotReaderTest {
    private static final Instant FROM = Instant.parse("2026-12-12T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-13T00:00:00Z");
    private static final Instant SNAPSHOT = TO;

    @Test
    void readsAllAccountPagesWithTheSameWatermark() {
        ReconciliationSourceSnapshotService sources = mock(ReconciliationSourceSnapshotService.class);
        AccountJournalSnapshotVO item = mock(AccountJournalSnapshotVO.class);
        when(sources.accountJournals(any())).thenReturn(
                new AccountJournalSnapshotPageVO(List.of(item), Instant.parse("2026-12-12T01:00:00Z"),
                        java.util.UUID.randomUUID(), true, SNAPSHOT, TO, true),
                new AccountJournalSnapshotPageVO(List.of(), null, null, false, SNAPSHOT, TO, true));

        var read = new ReconciliationSourceSnapshotReader(sources).accountJournals(FROM, TO);

        assertThat(read.items()).containsExactly(item);
        assertThat(read.snapshotAt()).isEqualTo(SNAPSHOT);
        assertThat(read.complete()).isTrue();
    }

    @Test
    void rejectsAnIncompleteTransactionSourceBeforeItCanBeMatched() {
        ReconciliationSourceSnapshotService sources = mock(ReconciliationSourceSnapshotService.class);
        TransactionReconciliationSnapshotVO item = mock(TransactionReconciliationSnapshotVO.class);
        when(sources.transactions(any())).thenReturn(new TransactionReconciliationSnapshotPageVO(
                List.of(item), null, null, null, false, SNAPSHOT, SNAPSHOT, false));

        assertThatThrownBy(() -> new ReconciliationSourceSnapshotReader(sources).transactions(FROM, TO))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("incomplete");
    }

    @Test
    void rejectsAnAccountCursorThatMovesBackwardInDatabaseSortOrder() {
        ReconciliationSourceSnapshotService sources = mock(ReconciliationSourceSnapshotService.class);
        Instant createdAt = Instant.parse("2026-12-12T08:00:00Z");
        when(sources.accountJournals(any())).thenReturn(
                new AccountJournalSnapshotPageVO(List.of(mock(AccountJournalSnapshotVO.class)), createdAt,
                        UUID.fromString("f0000000-0000-4000-8000-000000000001"), true, SNAPSHOT, TO, true),
                new AccountJournalSnapshotPageVO(List.of(mock(AccountJournalSnapshotVO.class)), createdAt,
                        UUID.fromString("10000000-0000-4000-8000-000000000001"), true, SNAPSHOT, TO, true));

        assertThatThrownBy(() -> new ReconciliationSourceSnapshotReader(sources).accountJournals(FROM, TO))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("invalid cursor");
    }

    @Test
    void rejectsTransactionRecordTypeCursorThatMovesBackwardInSqlSortOrder() {
        ReconciliationSourceSnapshotService sources = mock(ReconciliationSourceSnapshotService.class);
        Instant createdAt = Instant.parse("2026-12-12T08:00:00Z");
        when(sources.transactions(any())).thenReturn(
                new TransactionReconciliationSnapshotPageVO(List.of(mock(TransactionReconciliationSnapshotVO.class)),
                        createdAt, "operation", com.onecard.transaction.api.dto.TransactionReconciliationType.DEBIT,
                        true, SNAPSHOT, TO, true),
                new TransactionReconciliationSnapshotPageVO(List.of(mock(TransactionReconciliationSnapshotVO.class)),
                        createdAt, "operation", com.onecard.transaction.api.dto.TransactionReconciliationType.CREDIT,
                        true, SNAPSHOT, TO, true));

        assertThatThrownBy(() -> new ReconciliationSourceSnapshotReader(sources).transactions(FROM, TO))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("invalid cursor");
    }
}
