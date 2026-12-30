package com.onecard.account.service;

import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.ChangeAccountStatusDTO;
import com.onecard.account.dto.CloseMyAccountDTO;
import com.onecard.account.mapper.AccountDataMapper;
import com.onecard.account.vo.AccountClosureStateVO;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SelfAccountClosureService {
    private final AccountDomainService accounts;
    private final AccountDataMapper mapper;

    public SelfAccountClosureService(AccountDomainService accounts, AccountDataMapper mapper) {
        this.accounts = accounts;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public AccountClosureStateVO state(UUID accountId) {
        return new AccountClosureStateVO(accounts.getAccount(accountId).status(), mapper.boundCards(accountId));
    }

    public AccountClosureStateVO close(UUID accountId, CloseMyAccountDTO request) {
        var account = accounts.changeAccountStatus(accountId, new ChangeAccountStatusDTO(
                request.operationId().toString(), AccountStatus.CLOSED, request.reason()), "user:" + accountId);
        return new AccountClosureStateVO(account.status(), 0);
    }
}
