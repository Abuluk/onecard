package com.onecard.account.service;

import com.onecard.account.api.dto.AccountPostedSpendingQuery;
import com.onecard.account.api.dto.AccountPostedSpendingVO;
import com.onecard.account.mapper.AccountPostedSpendingMapper;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountPostedSpendingService {
    private final AccountPostedSpendingMapper mapper;

    public AccountPostedSpendingService(AccountPostedSpendingMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public AccountPostedSpendingVO totals(UUID accountId, AccountPostedSpendingQuery query) {
        var days = query.days().stream().distinct().sorted().toList();
        return new AccountPostedSpendingVO(accountId, mapper.totals(accountId, query.before(), days));
    }
}
