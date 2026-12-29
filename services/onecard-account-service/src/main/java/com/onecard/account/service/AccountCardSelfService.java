package com.onecard.account.service;

import com.onecard.account.api.dto.CardStatus;
import com.onecard.account.api.dto.ChangeCardStatusDTO;
import com.onecard.account.dto.ChangeMyCardStatusDTO;
import com.onecard.account.dto.CardholderCardStatus;
import com.onecard.account.dto.MyCardStatus;
import com.onecard.account.vo.MyCardVO;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountCardSelfService {
    private final AccountDomainService accounts;

    public AccountCardSelfService(AccountDomainService accounts) {
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public List<MyCardVO> list(UUID accountId) {
        return accounts.cards(accountId).stream()
                .map(card -> new MyCardVO(card.cardId(), card.issuer(), toSelfServiceStatus(card.status())))
                .toList();
    }

    @Transactional
    public MyCardVO changeStatus(UUID accountId, UUID cardId, ChangeMyCardStatusDTO request) {
        CardStatus targetStatus = request.targetStatus() == CardholderCardStatus.LOST
                ? CardStatus.LOST
                : CardStatus.ACTIVE;
        String actor = "user:" + accountId;
        var changed = accounts.changeCardStatusForAccount(accountId, cardId,
                new ChangeCardStatusDTO(request.operationId().toString(), targetStatus, request.reason()), actor);
        return new MyCardVO(changed.cardId(), changed.issuer(), toSelfServiceStatus(changed.status()));
    }

    private static MyCardStatus toSelfServiceStatus(CardStatus status) {
        return MyCardStatus.valueOf(status.name());
    }
}
