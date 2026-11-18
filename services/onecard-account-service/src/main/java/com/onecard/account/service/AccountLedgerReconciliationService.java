package com.onecard.account.service;

import com.onecard.account.mapper.AccountReconciliationMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class AccountLedgerReconciliationService {

    private final AccountReconciliationMapper mapper;

    public AccountLedgerReconciliationService(AccountReconciliationMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReconciliationResult reconcile() {
        return new ReconciliationResult(mapper.accountCount(), mapper.accountMismatches().stream()
                .map(item -> new AccountMismatch(item.accountId(), item.bookBalance(), item.availableBalance(),
                        item.reservedBalance(), item.ledgerAvailableBalance(), item.ledgerReservedBalance())).toList(),
                mapper.unbalancedJournalIds());
    }

    public record ReconciliationResult(int accountCount, List<AccountMismatch> accountMismatches,
            List<UUID> unbalancedJournalIds) {
        public ReconciliationResult {
            accountMismatches = List.copyOf(accountMismatches);
            unbalancedJournalIds = List.copyOf(unbalancedJournalIds);
        }
    }

    public record AccountMismatch(UUID accountId, BigDecimal bookBalance, BigDecimal availableBalance,
            BigDecimal reservedBalance, BigDecimal ledgerAvailableBalance, BigDecimal ledgerReservedBalance) {
    }
}
