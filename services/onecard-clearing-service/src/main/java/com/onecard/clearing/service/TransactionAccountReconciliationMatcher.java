package com.onecard.clearing.service;

import com.onecard.account.api.dto.AccountJournalSnapshotVO;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotVO;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class TransactionAccountReconciliationMatcher {

    public ReconciliationResult reconcile(List<TransactionReconciliationSnapshotVO> transactions,
            List<AccountJournalSnapshotVO> journals, Set<String> paymentOperationIds) {
        Map<String, AccountJournalSnapshotVO> journalsByOperation = new HashMap<>();
        Map<UUID, AccountJournalSnapshotVO> journalsById = new HashMap<>();
        for (AccountJournalSnapshotVO journal : journals) {
            journalsByOperation.put(journal.operationId(), journal);
            journalsById.put(journal.journalId(), journal);
        }

        List<Difference> differences = new ArrayList<>();
        Set<String> transactionOperationIds = new HashSet<>();
        Set<UUID> transactionJournalIds = new HashSet<>();
        Set<String> terminalSequences = new HashSet<>();
        Set<UUID> messageIds = new HashSet<>();
        for (TransactionReconciliationSnapshotVO transaction : transactions) {
            transactionOperationIds.add(transaction.operationId());
            if (transaction.journalId() != null) transactionJournalIds.add(transaction.journalId());
            String terminalKey = terminalKey(transaction);
            if (terminalKey != null && !terminalSequences.add(terminalKey)) {
                differences.add(difference(transaction, null, "DUPLICATE_TERMINAL_SEQUENCE"));
            }
            if (transaction.messageId() != null && !messageIds.add(transaction.messageId())) {
                differences.add(difference(transaction, null, "DUPLICATE_DEVICE_MESSAGE"));
            }

            AccountJournalSnapshotVO journal = journalsByOperation.get(transaction.operationId());
            if (journal == null && transaction.journalId() != null) journal = journalsById.get(transaction.journalId());
            if (journal == null) {
                if (requiresJournal(transaction)) differences.add(difference(transaction, null,
                        transaction.recordType() == TransactionReconciliationType.OFFLINE_CONSUMPTION
                                ? "OFFLINE_ACCOUNT_JOURNAL_MISSING" : "ACCOUNT_JOURNAL_MISSING"));
                if (!isTerminalState(transaction.state())) differences.add(difference(transaction, null,
                        "TRANSACTION_STATE_NOT_FINAL"));
                continue;
            }
            if (!isTerminalState(transaction.state())) {
                differences.add(difference(transaction, journal, "TRANSACTION_STATE_NOT_FINAL"));
            }
            if (transaction.journalId() != null && !transaction.journalId().equals(journal.journalId())) {
                differences.add(difference(transaction, journal, "JOURNAL_ID_MISMATCH"));
            }
            if (transaction.amount().compareTo(journal.amount()) != 0) {
                differences.add(difference(transaction, journal, "TRANSACTION_ACCOUNT_AMOUNT_MISMATCH"));
            }
            if (!transaction.currency().name().equals(journal.currency().name())) {
                differences.add(difference(transaction, journal, "TRANSACTION_ACCOUNT_CURRENCY_MISMATCH"));
            }
            if (!isBalanced(journal)) differences.add(difference(transaction, journal, "ACCOUNT_JOURNAL_UNBALANCED"));
        }
        for (AccountJournalSnapshotVO journal : journals) {
            if (transactionOperationIds.contains(journal.operationId())
                    || transactionJournalIds.contains(journal.journalId())) continue;
            if (!isBalanced(journal)) differences.add(difference(journal, "ACCOUNT_JOURNAL_UNBALANCED"));
            if (paymentOperationIds.contains(journal.operationId())) continue;
            String code = orphanCode(journal);
            if (code != null) differences.add(difference(journal, code));
        }
        differences.sort(Comparator.comparing(Difference::operationId)
                .thenComparing(Difference::recordType)
                .thenComparing(Difference::differenceCode));
        return new ReconciliationResult(differences);
    }

    private static String orphanCode(AccountJournalSnapshotVO journal) {
        if (journal.operationType() == AccountOperationType.DEBIT
                || journal.operationType() == AccountOperationType.RESERVATION_SETTLEMENT) {
            return "ACCOUNT_JOURNAL_WITHOUT_TRANSACTION";
        }
        if (journal.operationType() == AccountOperationType.CREDIT
                && "PAYMENT_CHANNEL".equals(journal.sourceType())) {
            return "PAYMENT_ACCOUNT_JOURNAL_WITHOUT_PAYMENT";
        }
        if (journal.operationType() == AccountOperationType.CREDIT_REVERSAL
                && "PAYMENT_REFUND".equals(journal.sourceType())) {
            return "PAYMENT_REVERSAL_JOURNAL_WITHOUT_REFUND";
        }
        return null;
    }

    private static boolean requiresJournal(TransactionReconciliationSnapshotVO transaction) {
        if (transaction.recordType() == TransactionReconciliationType.DEBIT
                || transaction.recordType() == TransactionReconciliationType.CREDIT) {
            return "COMPLETED".equals(transaction.state());
        }
        return "POSTED".equals(transaction.state()) || "RECONCILED".equals(transaction.state())
                || "COMPENSATED".equals(transaction.state());
    }

    private static boolean isTerminalState(String state) {
        return "COMPLETED".equals(state) || "POSTED".equals(state) || "RECONCILED".equals(state)
                || "COMPENSATED".equals(state) || "REJECTED".equals(state)
                || "REJECTED_RECONCILED".equals(state);
    }

    private static boolean isBalanced(AccountJournalSnapshotVO journal) {
        BigDecimal debit = journal.lines().stream().map(line -> line.debitAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credit = journal.lines().stream().map(line -> line.creditAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return debit.compareTo(journal.amount()) == 0 && credit.compareTo(journal.amount()) == 0;
    }

    private static String terminalKey(TransactionReconciliationSnapshotVO transaction) {
        if (transaction.tenantId() == null || transaction.terminalId() == null
                || transaction.localSequence() == null) return null;
        return transaction.tenantId() + "|" + transaction.terminalId() + "|" + transaction.localSequence();
    }

    private static Difference difference(TransactionReconciliationSnapshotVO transaction,
            AccountJournalSnapshotVO journal, String code) {
        return new Difference(transaction.operationId(), transaction.recordType().name(), transaction.accountId(),
                transaction.journalId(), journal == null ? null : journal.journalId(), transaction.amount(),
                journal == null ? null : journal.amount(), transaction.currency().name(), code,
                transaction.tenantId(), transaction.terminalId(), transaction.localSequence(), transaction.messageId());
    }

    private static Difference difference(AccountJournalSnapshotVO journal, String code) {
        return new Difference(journal.operationId(), "ACCOUNT_JOURNAL", journal.accountId(), null,
                journal.journalId(), null, journal.amount(), journal.currency().name(), code,
                null, null, null, null);
    }

    public record ReconciliationResult(List<Difference> differences) {
        public ReconciliationResult {
            differences = List.copyOf(differences);
        }
    }

    public record Difference(String operationId, String recordType, UUID accountId,
            UUID transactionJournalId, UUID accountJournalId, BigDecimal transactionAmount,
            BigDecimal accountAmount, String currency, String differenceCode, String tenantId,
            String terminalId, Long localSequence, UUID messageId) {
    }
}
