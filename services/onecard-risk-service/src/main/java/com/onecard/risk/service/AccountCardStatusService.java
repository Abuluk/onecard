package com.onecard.risk.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.account.api.dto.CardStatus;
import com.onecard.account.api.dto.CardVO;
import com.onecard.common.result.Result;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AccountCardStatusService {
    private static final Logger LOG = LoggerFactory.getLogger(AccountCardStatusService.class);
    enum Status { ACTIVE, REJECTED, UNAVAILABLE }

    private final AccountServiceClient client;

    public AccountCardStatusService(AccountServiceClient client) {
        this.client = client;
    }

    Status check(UUID accountId, UUID cardId) {
        try {
            Result<AccountVO> accountResult = client.getAccount(accountId);
            if (accountResult == null || !"SUCCESS".equals(accountResult.code()) || accountResult.data() == null
                    || !accountId.equals(accountResult.data().accountId()) || accountResult.data().status() == null) {
                return Status.UNAVAILABLE;
            }
            if (accountResult.data().status() != AccountStatus.ACTIVE) return Status.REJECTED;
            Result<CardVO> cardResult = client.getCard(cardId);
            if (cardResult == null || !"SUCCESS".equals(cardResult.code()) || cardResult.data() == null
                    || !cardId.equals(cardResult.data().cardId()) || cardResult.data().status() == null) {
                return Status.UNAVAILABLE;
            }
            CardVO card = cardResult.data();
            return card.status() == CardStatus.ACTIVE && accountId.equals(card.accountId())
                    ? Status.ACTIVE : Status.REJECTED;
        } catch (RuntimeException exception) {
            RuntimeException safeStack = new RuntimeException("Account status lookup failed");
            safeStack.setStackTrace(exception.getStackTrace());
            LOG.warn("Account status lookup unavailable, exceptionType={}", exception.getClass().getName(), safeStack);
            return Status.UNAVAILABLE;
        }
    }
}
