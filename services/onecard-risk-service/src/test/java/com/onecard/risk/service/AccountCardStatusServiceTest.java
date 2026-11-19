package com.onecard.risk.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.account.api.dto.CardStatus;
import com.onecard.account.api.dto.CardVO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.common.result.Result;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doReturn;

class AccountCardStatusServiceTest {
    private final AccountServiceClient client = mock(AccountServiceClient.class);
    private final AccountCardStatusService service = new AccountCardStatusService(client);
    private final UUID accountId = UUID.randomUUID();
    private final UUID cardId = UUID.randomUUID();

    @Test
    void requiresActiveAccountAndActiveCardBoundToIt() {
        when(client.getAccount(accountId)).thenReturn(Result.success(account(AccountStatus.ACTIVE)));
        when(client.getCard(cardId)).thenReturn(Result.success(card(CardStatus.ACTIVE, accountId)));
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.ACTIVE);
        when(client.getCard(cardId)).thenReturn(Result.success(card(CardStatus.FROZEN, accountId)));
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.REJECTED);
        when(client.getCard(cardId)).thenReturn(Result.success(card(CardStatus.ACTIVE, UUID.randomUUID())));
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.REJECTED);
        when(client.getAccount(accountId)).thenReturn(Result.success(account(AccountStatus.FROZEN)));
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.REJECTED);
    }

    @Test
    void missingOrMalformedResponsesAndDownstreamFailureAreUnavailable() {
        when(client.getAccount(accountId)).thenReturn(Result.failure("UNAVAILABLE", "downstream"));
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.UNAVAILABLE);
        when(client.getAccount(accountId)).thenReturn(Result.success(account(AccountStatus.ACTIVE)));
        when(client.getCard(cardId)).thenReturn(Result.success(null));
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.UNAVAILABLE);
        when(client.getCard(cardId)).thenThrow(new IllegalStateException("timeout"));
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.UNAVAILABLE);
        doReturn(Result.success(new CardVO(UUID.randomUUID(), "issuer", CardStatus.ACTIVE, accountId)))
                .when(client).getCard(cardId);
        assertThat(service.check(accountId, cardId)).isEqualTo(AccountCardStatusService.Status.UNAVAILABLE);
    }

    private AccountVO account(AccountStatus status) {
        return new AccountVO(accountId, "test", "subject", status, CurrencyCode.CNY);
    }

    private CardVO card(CardStatus status, UUID owner) {
        return new CardVO(cardId, "issuer", status, owner);
    }
}
