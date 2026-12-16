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
            List<AccountJournalSnapshotVO> journals, List<PaymentAccountOperationEvidence> paymentOperations) {
        Map<String, AccountJournalSnapshotVO> journalsByOperation = new HashMap<>();
        Map<UUID, AccountJournalSnapshotVO> journalsById = new HashMap<>();
        for (AccountJournalSnapshotVO journal : journals) {
            journalsByOperation.put(journal.operationId(), journal);
            journalsById.put(journal.journalId(), journal);
        }

        List<Difference> differences = new ArrayList<>();
        Set<String> transactionOperationIds = new HashSet<>();
        Set<UUID> transactionJournalIds = new HashSet<>();
        Set<String> reservationReleaseOperationIds = new HashSet<>();
        Map<String, TransactionReconciliationSnapshotVO> transactionsByOperation = new HashMap<>();
        Set<String> terminalSequences = new HashSet<>();
        Set<UUID> messageIds = new HashSet<>();
        for (TransactionReconciliationSnapshotVO transaction : transactions) {
            transactionOperationIds.add(transaction.operationId());
            transactionsByOperation.put(transaction.operationId(), transaction);
            if (transaction.journalId() != null) transactionJournalIds.add(transaction.journalId());
            if (transaction.reservationReleaseOperationId() != null) {
                reservationReleaseOperationIds.add(transaction.reservationReleaseOperationId());
                AccountJournalSnapshotVO release = journalsByOperation.get(transaction.reservationReleaseOperationId());
                if (release != null) {
                    if (release.operationType() != AccountOperationType.RESERVATION_RELEASE) {
                        differences.add(difference(transaction, release, "OFFLINE_RESERVATION_RELEASE_TYPE_MISMATCH"));
                    }
                    if (!transaction.accountId().equals(release.accountId())) {
                        differences.add(difference(transaction, release, "OFFLINE_RESERVATION_RELEASE_ACCOUNT_MISMATCH"));
                    }
                    if (transaction.amount().compareTo(release.amount()) != 0) {
                        differences.add(difference(transaction, release, "OFFLINE_RESERVATION_RELEASE_AMOUNT_MISMATCH"));
                    }
                    if (!transaction.currency().name().equals(release.currency().name())) {
                        differences.add(difference(transaction, release, "OFFLINE_RESERVATION_RELEASE_CURRENCY_MISMATCH"));
                    }
                    if (!isBalanced(release)) {
                        differences.add(difference(transaction, release, "ACCOUNT_JOURNAL_UNBALANCED"));
                    }
                }
            }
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
            if (!transaction.accountId().equals(journal.accountId())) {
                differences.add(difference(transaction, journal, "TRANSACTION_ACCOUNT_ID_MISMATCH"));
            }
            if (!operationTypeMatches(transaction, journal)) {
                differences.add(difference(transaction, journal, "TRANSACTION_ACCOUNT_OPERATION_TYPE_MISMATCH"));
            }
            if (transaction.amount().compareTo(journal.amount()) != 0) {
                differences.add(difference(transaction, journal, "TRANSACTION_ACCOUNT_AMOUNT_MISMATCH"));
            }
            if (!transaction.currency().name().equals(journal.currency().name())) {
                differences.add(difference(transaction, journal, "TRANSACTION_ACCOUNT_CURRENCY_MISMATCH"));
            }
            if (!isBalanced(journal)) differences.add(difference(transaction, journal, "ACCOUNT_JOURNAL_UNBALANCED"));
        }
        Set<String> paymentOperationIds = new HashSet<>();
        for (PaymentAccountOperationEvidence payment : paymentOperations) {
            paymentOperationIds.add(payment.operationId());
            if (!payment.inRange()) continue;
            TransactionReconciliationSnapshotVO transaction = transactionsByOperation.get(payment.operationId());
            AccountJournalSnapshotVO journal = journalsByOperation.get(payment.operationId());
            if (journal == null && payment.sourceJournalId() != null) {
                journal = journalsById.get(payment.sourceJournalId());
            }

            if ("PAYMENT".equals(payment.recordType()) && transaction != null) {
                if (!payment.accountId().equals(transaction.accountId())) {
                    differences.add(difference(payment, journal, "PAYMENT_TRANSACTION_ACCOUNT_ID_MISMATCH"));
                }
                if (transaction.recordType() != TransactionReconciliationType.CREDIT) {
                    differences.add(difference(payment, journal, "PAYMENT_TRANSACTION_TYPE_MISMATCH"));
                }
                UUID transactionJournalId = transaction.journalId() != null
                        ? transaction.journalId() : journal == null ? null : journal.journalId();
                if (payment.sourceJournalId() != null && transactionJournalId != null
                        && !payment.sourceJournalId().equals(transactionJournalId)) {
                    differences.add(difference(payment, journal, "PAYMENT_TRANSACTION_JOURNAL_ID_MISMATCH"));
                }
                if (payment.accountPosted() && payment.sourceJournalId() == null) {
                    differences.add(difference(payment, journal, "PAYMENT_ACCOUNT_JOURNAL_ID_MISSING"));
                }
                if (payment.accountPosted() && journal == null) {
                    differences.add(difference(payment, null, "PAYMENT_ACCOUNT_JOURNAL_MISSING"));
                }
                if (payment.sourceAmount().compareTo(transaction.amount()) != 0) {
                    differences.add(difference(payment, journal, "PAYMENT_TRANSACTION_AMOUNT_MISMATCH"));
                }
                if (!payment.currency().equals(transaction.currency().name())) {
                    differences.add(difference(payment, journal, "PAYMENT_TRANSACTION_CURRENCY_MISMATCH"));
                }
                if (!payment.accountPosted() && isTerminalState(transaction.state())) {
                    differences.add(difference(payment, journal, "PAYMENT_TRANSACTION_STATUS_MISMATCH"));
                }
                continue;
            }

            if (transaction == null && "PAYMENT".equals(payment.recordType()) && payment.accountPosted()) {
                differences.add(difference(payment, journal, "PAYMENT_TRANSACTION_MISSING"));
            }
            if (journal == null) {
                if (payment.accountPosted()) {
                    differences.add(difference(payment, null, payment.recordType().equals("PAYMENT")
                            ? "PAYMENT_ACCOUNT_JOURNAL_MISSING" : "PAYMENT_REFUND_JOURNAL_MISSING"));
                }
                continue;
            }
            if ("PAYMENT_REFUND".equals(payment.recordType())
                    && !java.util.Objects.equals(payment.originalOperationId(), journal.originalOperationId())) {
                differences.add(difference(payment, journal, "PAYMENT_REFUND_ORIGINAL_OPERATION_MISMATCH"));
            }
            if (!payment.accountPosted()) {
                differences.add(difference(payment, journal, payment.recordType().equals("PAYMENT")
                        ? "PAYMENT_ACCOUNT_JOURNAL_STATUS_MISMATCH" : "PAYMENT_REFUND_JOURNAL_STATUS_MISMATCH"));
            }
            if (!payment.operationId().equals(journal.operationId())) {
                differences.add(difference(payment, journal, "PAYMENT_ACCOUNT_OPERATION_ID_MISMATCH"));
            }
            if (!payment.accountId().equals(journal.accountId())) {
                differences.add(difference(payment, journal, "PAYMENT_ACCOUNT_ID_MISMATCH"));
            }
            AccountOperationType expectedOperationType = "PAYMENT".equals(payment.recordType())
                    ? AccountOperationType.CREDIT : AccountOperationType.CREDIT_REVERSAL;
            if (journal.operationType() != expectedOperationType) {
                differences.add(difference(payment, journal, "PAYMENT_ACCOUNT_OPERATION_TYPE_MISMATCH"));
            }
            if (payment.sourceJournalId() != null && !payment.sourceJournalId().equals(journal.journalId())) {
                differences.add(difference(payment, journal, "PAYMENT_ACCOUNT_JOURNAL_ID_MISMATCH"));
            }
            if (payment.sourceAmount().compareTo(journal.amount()) != 0) {
                differences.add(difference(payment, journal, "PAYMENT_ACCOUNT_AMOUNT_MISMATCH"));
            }
            if (!payment.currency().equals(journal.currency().name())) {
                differences.add(difference(payment, journal, "PAYMENT_ACCOUNT_CURRENCY_MISMATCH"));
            }
            if (!isBalanced(journal)) differences.add(difference(payment, journal, "ACCOUNT_JOURNAL_UNBALANCED"));
        }
        for (AccountJournalSnapshotVO journal : journals) {
            if (transactionOperationIds.contains(journal.operationId())
                    || transactionJournalIds.contains(journal.journalId())
                    || paymentOperationIds.contains(journal.operationId())
                    || reservationReleaseOperationIds.contains(journal.operationId())) continue;
            if (!isBalanced(journal)) differences.add(difference(journal, "ACCOUNT_JOURNAL_UNBALANCED"));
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
        if (journal.operationType() == AccountOperationType.RESERVATION_RELEASE
                && journal.operationId().startsWith("offline-reconcile:")) {
            return "OFFLINE_RESERVATION_RELEASE_WITHOUT_TRANSACTION";
        }
        return null;
    }

    private static boolean operationTypeMatches(TransactionReconciliationSnapshotVO transaction,
            AccountJournalSnapshotVO journal) {
        return switch (transaction.recordType()) {
            case DEBIT -> journal.operationType() == AccountOperationType.DEBIT;
            case CREDIT -> journal.operationType() == AccountOperationType.CREDIT;
            case OFFLINE_CONSUMPTION -> journal.operationType() == AccountOperationType.DEBIT
                    || journal.operationType() == AccountOperationType.RESERVATION_SETTLEMENT
                    || "COMPENSATED".equals(transaction.state())
                            && journal.operationType() == AccountOperationType.RESERVATION_RELEASE;
        };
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
        return new Difference(null, transaction.operationId(), transaction.recordType().name(), transaction.accountId(),
                transaction.journalId(), journal == null ? null : journal.journalId(), transaction.amount(),
                journal == null ? null : journal.amount(), transaction.currency().name(), code,
                transaction.tenantId(), transaction.terminalId(), transaction.localSequence(), transaction.messageId());
    }

    private static Difference difference(AccountJournalSnapshotVO journal, String code) {
        return new Difference(null, journal.operationId(), "ACCOUNT_JOURNAL", journal.accountId(), null,
                journal.journalId(), null, journal.amount(), journal.currency().name(), code,
                null, null, null, null);
    }

    private static Difference difference(PaymentAccountOperationEvidence payment,
            AccountJournalSnapshotVO journal, String code) {
        return new Difference(null, payment.operationId(), payment.recordType(), payment.accountId(),
                payment.sourceJournalId(), journal == null ? null : journal.journalId(), payment.sourceAmount(),
                journal == null ? null : journal.amount(), payment.currency(), code, null, null, null, null);
    }

    public record ReconciliationResult(List<Difference> differences) {
        public ReconciliationResult {
            differences = List.copyOf(differences);
        }
    }

    public record PaymentAccountOperationEvidence(
            String operationId,
            String originalOperationId,
            String recordType,
            UUID accountId,
            UUID sourceJournalId, BigDecimal sourceAmount, String currency, boolean inRange, boolean accountPosted) {
    }

    public record Difference(UUID differenceId, String operationId, String recordType, UUID accountId,
            UUID sourceJournalId, UUID accountJournalId, BigDecimal sourceAmount,
            BigDecimal accountAmount, String currency, String differenceCode, String tenantId,
            String terminalId, Long localSequence, UUID messageId) {
    }
}
