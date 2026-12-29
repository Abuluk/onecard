package com.onecard.clearing.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotPageVO;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotQuery;
import org.springframework.stereotype.Service;

@Service
public class ReconciliationSourceSnapshotService {
    private final AccountServiceClient accounts;
    private final TransactionServiceClient transactions;

    public ReconciliationSourceSnapshotService(AccountServiceClient accounts, TransactionServiceClient transactions) {
        this.accounts = accounts;
        this.transactions = transactions;
    }

    public AccountJournalSnapshotPageVO accountJournals(AccountJournalSnapshotQuery query) {
        Result<AccountJournalSnapshotPageVO> result = accounts.findJournalSnapshots(query);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            throw sourceUnavailable(result == null ? null : result.code(), "ACCOUNT_RECONCILIATION_UNAVAILABLE");
        }
        return result.data();
    }

    public TransactionReconciliationSnapshotPageVO transactions(TransactionReconciliationQuery query) {
        Result<TransactionReconciliationSnapshotPageVO> result = transactions.findReconciliationSnapshots(query);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            throw sourceUnavailable(result == null ? null : result.code(), "TRANSACTION_RECONCILIATION_UNAVAILABLE");
        }
        return result.data();
    }

    public VoucherRedemptionSnapshotPageVO voucherRedemptions(VoucherRedemptionSnapshotQuery query) {
        Result<VoucherRedemptionSnapshotPageVO> result = transactions.findVoucherRedemptionSnapshots(query);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            throw sourceUnavailable(result == null ? null : result.code(), "VOUCHER_SETTLEMENT_SOURCE_UNAVAILABLE");
        }
        return result.data();
    }

    private static BizException sourceUnavailable(String code, String fallbackCode) {
        String safeCode = code == null || code.isBlank() || "SUCCESS".equals(code) ? fallbackCode : code;
        return new BizException(safeCode, "Reconciliation source snapshot is unavailable");
    }
}
