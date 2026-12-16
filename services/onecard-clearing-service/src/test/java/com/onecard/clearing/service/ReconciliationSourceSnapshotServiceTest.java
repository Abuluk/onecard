package com.onecard.clearing.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReconciliationSourceSnapshotServiceTest {

    @Test
    void returnsSourcePagesFromTheirOwningServiceContracts() {
        AccountServiceClient accounts = mock(AccountServiceClient.class);
        TransactionServiceClient transactions = mock(TransactionServiceClient.class);
        var accountQuery = new AccountJournalSnapshotQuery(Instant.EPOCH, Instant.EPOCH.plusSeconds(60),
                null, null, 100, null);
        var transactionQuery = new TransactionReconciliationQuery(Instant.EPOCH, Instant.EPOCH.plusSeconds(60),
                null, null, null, 100, null);
        var accountPage = new AccountJournalSnapshotPageVO(List.of(), null, null, false, Instant.EPOCH,
                Instant.EPOCH, false);
        var transactionPage = new TransactionReconciliationSnapshotPageVO(List.of(), null, null, null, false,
                Instant.EPOCH, Instant.EPOCH, false);
        when(accounts.findJournalSnapshots(accountQuery)).thenReturn(Result.success(accountPage));
        when(transactions.findReconciliationSnapshots(transactionQuery)).thenReturn(Result.success(transactionPage));

        var source = new ReconciliationSourceSnapshotService(accounts, transactions);

        assertThat(source.accountJournals(accountQuery)).isSameAs(accountPage);
        assertThat(source.transactions(transactionQuery)).isSameAs(transactionPage);
    }

    @Test
    void doesNotTreatDownstreamFallbackAsAnEmptySuccessfulPage() {
        AccountServiceClient accounts = mock(AccountServiceClient.class);
        TransactionServiceClient transactions = mock(TransactionServiceClient.class);
        var accountQuery = new AccountJournalSnapshotQuery(Instant.EPOCH, Instant.EPOCH.plusSeconds(60),
                null, null, 100, null);
        var transactionQuery = new TransactionReconciliationQuery(Instant.EPOCH, Instant.EPOCH.plusSeconds(60),
                null, null, null, 100, null);
        when(accounts.findJournalSnapshots(accountQuery))
                .thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "Account service is unavailable"));
        when(transactions.findReconciliationSnapshots(transactionQuery))
                .thenReturn(Result.failure("TRANSACTION_UNAVAILABLE", "Transaction service is unavailable"));

        var source = new ReconciliationSourceSnapshotService(accounts, transactions);

        assertThatThrownBy(() -> source.accountJournals(accountQuery))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).getCode()).isEqualTo("ACCOUNT_UNAVAILABLE"));
        assertThatThrownBy(() -> source.transactions(transactionQuery))
                .isInstanceOf(BizException.class)
                .satisfies(error -> assertThat(((BizException) error).getCode()).isEqualTo("TRANSACTION_UNAVAILABLE"));
    }
}
