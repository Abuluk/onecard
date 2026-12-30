package com.onecard.account.service;

import com.onecard.account.api.dto.AccountBalanceVO;
import com.onecard.account.entity.AccountClosureJournalEntry;
import com.onecard.account.mapper.AccountClosureMapper;
import com.onecard.account.vo.AccountClosurePreviewVO;
import com.onecard.account.vo.AccountClosurePreviewVO.RechargeSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountClosurePreviewService {
    private static final String PAYMENT_REFERENCE_PREFIX = "PAYMENT_INTENT:";
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private final AccountDomainService accounts;
    private final AccountClosureMapper closure;

    public AccountClosurePreviewService(AccountDomainService accounts, AccountClosureMapper closure) {
        this.accounts = accounts;
        this.closure = closure;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AccountClosurePreviewVO preview(UUID accountId) {
        AccountBalanceVO balance = accounts.getBalance(accountId);
        try (var rows = closure.journal(accountId)) {
            return replay(balance, rows.iterator());
        }
    }

    static AccountClosurePreviewVO replay(AccountBalanceVO balance, Iterator<AccountClosureJournalEntry> journal) {
        BigDecimal book = new BigDecimal(balance.bookBalance());
        var subsidy = new RechargeLot(null, -1, ZERO);
        BigDecimal crossOrderRefund = ZERO;
        Map<String, List<Allocation>> debits = new HashMap<>();
        BigDecimal unknown = ZERO;
        Map<String, RechargeLot> byOperation = new HashMap<>();
        var paymentIds = new HashSet<UUID>();
        var payments = new ArrayList<RechargeLot>();
        var available = new TreeMap<Integer, RechargeLot>();
        Instant lastPosted = null;
        while (journal.hasNext()) {
            var entry = journal.next();
            if (entry.postedAt().equals(lastPosted)) return manual(balance);
            lastPosted = entry.postedAt();
            BigDecimal amount = entry.amount();
            if ("REVERSAL".equals(entry.journalType())) {
                List<Allocation> allocations = debits.get(entry.originalOperationId());
                if (allocations == null) return manual(balance);
                BigDecimal restored = amount;
                for (var allocation : allocations.reversed()) {
                    BigDecimal part = allocation.amount.min(restored);
                    allocation.amount = allocation.amount.subtract(part);
                    allocation.lot.spent = allocation.lot.spent.subtract(part);
                    if (allocation.lot.paymentId != null && part.signum() > 0) {
                        available.put(allocation.lot.order, allocation.lot);
                    }
                    restored = restored.subtract(part);
                }
                if (restored.signum() != 0) return manual(balance);
                continue;
            }
            if (amount.signum() > 0) {
                UUID paymentId = paymentId(entry);
                if (paymentId != null) {
                    if (!paymentIds.add(paymentId)) return manual(balance);
                    var lot = new RechargeLot(paymentId, payments.size(), amount);
                    byOperation.put(entry.operationId(), lot);
                    payments.add(lot);
                    available.put(lot.order, lot);
                } else if ("CREDIT".equals(entry.journalType()) && "SUBSIDY_GRANT".equals(entry.sourceType())) {
                    subsidy.original = subsidy.original.add(amount);
                } else {
                    unknown = unknown.add(amount);
                }
                continue;
            }

            BigDecimal due = amount.abs();
            boolean refund = "CREDIT_REVERSAL".equals(entry.journalType());
            var allocations = new ArrayList<Allocation>();
            if (refund) {
                RechargeLot original = byOperation.get(entry.originalOperationId());
                if (original == null || original.refundedAgainstOrder.add(due).compareTo(original.original) > 0) {
                    return manual(balance);
                }
                original.refundedAgainstOrder = original.refundedAgainstOrder.add(due);
                due = debit(original, due, true, allocations);
                if (original.remaining().signum() == 0) available.remove(original.order);
                crossOrderRefund = crossOrderRefund.add(due);
            } else if (!"DEBIT".equals(entry.journalType()) && !"RESERVATION_SETTLEMENT".equals(entry.journalType())) {
                return manual(balance);
            }

            due = debit(subsidy, due, refund, allocations);
            if (due.signum() > 0 && unknown.signum() > 0) return manual(balance);
            while (due.signum() > 0 && !available.isEmpty()) {
                RechargeLot lot = available.firstEntry().getValue();
                due = debit(lot, due, refund, allocations);
                if (lot.remaining().signum() == 0) available.pollFirstEntry();
            }
            if (due.signum() != 0) return manual(balance);
            if (!refund) debits.put(entry.operationId(), allocations);
        }

        BigDecimal traceable = payments.stream().map(RechargeLot::remaining).reduce(ZERO, BigDecimal::add);
        BigDecimal nonRefundable = subsidy.remaining().add(unknown);
        if (traceable.add(nonRefundable).compareTo(book) != 0) return manual(balance);
        List<RechargeSource> sources = payments.stream()
                .map(lot -> new RechargeSource(lot.paymentId, lot.original.toPlainString(), lot.spent.toPlainString(),
                        lot.refundFunding.toPlainString(), lot.remaining().toPlainString())).toList();
        return new AccountClosurePreviewVO(balance.currency().name(), balance.bookBalance(), balance.reservedBalance(),
                traceable.toPlainString(), subsidy.remaining().toPlainString(), nonRefundable.toPlainString(), unknown.toPlainString(),
                crossOrderRefund.toPlainString(), unknown.signum() == 0, sources);
    }

    private static BigDecimal debit(RechargeLot lot, BigDecimal due, boolean refund, List<Allocation> allocations) {
        BigDecimal amount = lot.remaining().min(due);
        if (refund) {
            lot.refundFunding = lot.refundFunding.add(amount);
        } else if (amount.signum() > 0) {
            lot.spent = lot.spent.add(amount);
            allocations.add(new Allocation(lot, amount));
        }
        return due.subtract(amount);
    }

    private static AccountClosurePreviewVO manual(AccountBalanceVO balance) {
        return new AccountClosurePreviewVO(balance.currency().name(), balance.bookBalance(), balance.reservedBalance(),
                ZERO.toPlainString(), ZERO.toPlainString(), balance.bookBalance(), balance.bookBalance(),
                ZERO.toPlainString(), false, List.of());
    }

    private static UUID paymentId(AccountClosureJournalEntry entry) {
        if (!"CREDIT".equals(entry.journalType()) || !"PAYMENT_CHANNEL".equals(entry.sourceType())
                || entry.sourceRef() == null || !entry.sourceRef().startsWith(PAYMENT_REFERENCE_PREFIX)) return null;
        try {
            return UUID.fromString(entry.sourceRef().substring(PAYMENT_REFERENCE_PREFIX.length()));
        } catch (IllegalArgumentException invalidPaymentReference) {
            return null;
        }
    }

    private static final class RechargeLot {
        private final UUID paymentId;
        private final int order;
        private BigDecimal original;
        private BigDecimal spent = ZERO;
        private BigDecimal refundFunding = ZERO;
        private BigDecimal refundedAgainstOrder = ZERO;

        private RechargeLot(UUID paymentId, int order, BigDecimal original) {
            this.paymentId = paymentId;
            this.order = order;
            this.original = original;
        }

        private BigDecimal remaining() {
            return original.subtract(spent).subtract(refundFunding);
        }
    }

    private static final class Allocation {
        private final RechargeLot lot;
        private BigDecimal amount;

        private Allocation(RechargeLot lot, BigDecimal amount) {
            this.lot = lot;
            this.amount = amount;
        }
    }
}
