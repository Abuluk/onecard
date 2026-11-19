package com.onecard.account.api;

import com.onecard.account.api.dto.*;
import com.onecard.common.result.Result;
import java.util.UUID;
import org.springframework.cloud.openfeign.FallbackFactory;

public class AccountServiceFallbackFactory implements FallbackFactory<AccountServiceClient> {
    @Override
    public AccountServiceClient create(Throwable cause) {
        return new AccountServiceClient() {
            private <T> Result<T> unavailable() { return Result.failure("ACCOUNT_UNAVAILABLE", "Account service is unavailable"); }
            public Result<AccountVO> createAccount(CreateAccountDTO request) { return unavailable(); }
            public Result<AccountVO> getAccount(UUID accountId) { return unavailable(); }
            public Result<AccountBalanceVO> getAccountBalance(UUID accountId) { return unavailable(); }
            public Result<AccountVO> changeAccountStatus(UUID accountId, ChangeAccountStatusDTO request) { return unavailable(); }
            public Result<CardVO> registerCard(RegisterCardDTO request) { return unavailable(); }
            public Result<CardVO> getCard(UUID cardId) { return unavailable(); }
            public Result<CardVO> changeCardStatus(UUID cardId, ChangeCardStatusDTO request) { return unavailable(); }
            public Result<CardVO> bindCard(UUID accountId, UUID cardId, BindCardDTO request) { return unavailable(); }
            public Result<Void> unbindCard(UUID accountId, UUID cardId, String operationId, String reason) { return unavailable(); }
            public Result<AccountOperationVO> credit(CreditFundsDTO request) { return unavailable(); }
            public Result<AccountOperationVO> debit(DebitFundsDTO request) { return unavailable(); }
            public Result<DebitCommandVO> submitDebitCommand(DebitFundsDTO request) { return unavailable(); }
            public Result<DebitCommandVO> getDebitCommand(String operationId) { return unavailable(); }
            public Result<AccountOperationVO> reverse(ReverseFundsDTO request) { return unavailable(); }
            public Result<AccountOperationVO> getOperation(String operationId) { return unavailable(); }
            public Result<ReservationVO> createReservation(CreateReservationDTO request) { return unavailable(); }
            public Result<ReservationVO> settleReservation(UUID reservationId, SettleReservationDTO request) { return unavailable(); }
            public Result<ReservationVO> releaseReservation(UUID reservationId, ReleaseReservationDTO request) { return unavailable(); }
            public Result<ReservationVO> getReservation(UUID reservationId) { return unavailable(); }
        };
    }
}
