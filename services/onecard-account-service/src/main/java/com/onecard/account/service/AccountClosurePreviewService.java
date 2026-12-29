package com.onecard.account.service;

import com.onecard.account.api.dto.AccountBalanceVO;
import com.onecard.account.entity.AccountClosureJournalEntry;
import com.onecard.account.mapper.AccountClosureMapper;
import com.onecard.account.vo.AccountClosurePreviewVO;
import com.onecard.account.vo.AccountClosurePreviewVO.RechargeSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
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
        BigDecimal subsidy = ZERO;
        BigDecimal unknown = ZERO;
        Map<String, RechargeLot> byOperation = new HashMap<>();
        var paymentIds = new HashSet<UUID>();
        var payments = new ArrayList<RechargeLot>();
        var available = new ArrayDeque<RechargeLot>();
        Instant lastPosted = null;
        while (journal.hasNext()) {
            var entry = journal.next();
            if (entry.postedAt().equals(lastPosted)) return manual(balance);
            lastPosted = entry.postedAt();
            BigDecimal amount = entry.amount();
            if (amount.signum() > 0) {
                UUID paymentId = paymentId(entry);
                if (paymentId != null) {
                    if (!paymentIds.add(paymentId)) return manual(balance);
                    var lot = new RechargeLot(paymentId, amount);
                    byOperation.put(entry.operationId(), lot);
                    payments.add(lot);
                    available.add(lot);
                } else if ("CREDIT".equals(entry.journalType()) && "SUBSIDY_GRANT".equals(entry.sourceType())) {
                    subsidy = subsidy.add(amount);
                } else {
                    unknown = unknown.add(amount);
                }
                continue;
            }

            BigDecimal spent = amount.abs();
            if ("CREDIT_REVERSAL".equals(entry.journalType())) {
                RechargeLot original = byOperation.get(entry.originalOperationId());
                if (original == null || original.remaining.compareTo(spent) < 0) return manual(balance);
                original.remaining = original.remaining.subtract(spent);
                continue;
            }
            if (!"DEBIT".equals(entry.journalType()) && !"RESERVATION_SETTLEMENT".equals(entry.journalType())) {
                return manual(balance);
            }

            BigDecimal subsidySpent = subsidy.min(spent);
            subsidy = subsidy.subtract(subsidySpent);
            spent = spent.subtract(subsidySpent);
            if (spent.signum() > 0 && unknown.signum() > 0) return manual(balance);
            while (spent.signum() > 0 && !available.isEmpty()) {
                RechargeLot lot = available.getFirst();
                BigDecimal charged = lot.remaining.min(spent);
                lot.remaining = lot.remaining.subtract(charged);
                spent = spent.subtract(charged);
                if (lot.remaining.signum() == 0) available.removeFirst();
            }
            if (spent.signum() != 0) return manual(balance);
        }

        BigDecimal traceable = payments.stream().map(lot -> lot.remaining).reduce(ZERO, BigDecimal::add);
        BigDecimal manual = subsidy.add(unknown);
        if (traceable.add(manual).compareTo(book) != 0) return manual(balance);
        List<RechargeSource> sources = payments.stream().filter(lot -> lot.remaining.signum() > 0)
                .map(lot -> new RechargeSource(lot.paymentId, lot.remaining.toPlainString())).toList();
        return new AccountClosurePreviewVO(balance.currency().name(), balance.bookBalance(), balance.reservedBalance(),
                traceable.toPlainString(), manual.toPlainString(), unknown.signum() == 0, sources);
    }

    private static AccountClosurePreviewVO manual(AccountBalanceVO balance) {
        return new AccountClosurePreviewVO(balance.currency().name(), balance.bookBalance(), balance.reservedBalance(),
                ZERO.toPlainString(), balance.bookBalance(), false, List.of());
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
        private BigDecimal remaining;

        private RechargeLot(UUID paymentId, BigDecimal remaining) {
            this.paymentId = paymentId;
            this.remaining = remaining;
        }
    }
}
