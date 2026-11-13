package com.onecard.account.api;

import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "onecard-account-service", path = "/api/account/internal/v1")
public interface AccountServiceClient {

    @PostMapping("/accounts")
    Result<AccountVO> createAccount(@Valid @RequestBody CreateAccountDTO request);

    @GetMapping("/accounts/{accountId}")
    Result<AccountVO> getAccount(@PathVariable UUID accountId);

    @GetMapping("/accounts/{accountId}/balance")
    Result<AccountBalanceVO> getAccountBalance(@PathVariable UUID accountId);

    @PatchMapping("/accounts/{accountId}/status")
    Result<AccountVO> changeAccountStatus(
            @PathVariable UUID accountId, @Valid @RequestBody ChangeAccountStatusDTO request);

    @PostMapping("/cards")
    Result<CardVO> registerCard(@Valid @RequestBody RegisterCardDTO request);

    @GetMapping("/cards/{cardId}")
    Result<CardVO> getCard(@PathVariable UUID cardId);

    @PatchMapping("/cards/{cardId}/status")
    Result<CardVO> changeCardStatus(@PathVariable UUID cardId, @Valid @RequestBody ChangeCardStatusDTO request);

    @PutMapping("/accounts/{accountId}/cards/{cardId}")
    Result<CardVO> bindCard(
            @PathVariable UUID accountId, @PathVariable UUID cardId, @Valid @RequestBody BindCardDTO request);

    @DeleteMapping("/accounts/{accountId}/cards/{cardId}")
    Result<Void> unbindCard(
            @PathVariable UUID accountId,
            @PathVariable UUID cardId,
            @RequestParam String operationId,
            @RequestParam String reason);

    @PostMapping("/funds/credits")
    Result<AccountOperationVO> credit(@Valid @RequestBody CreditFundsDTO request);

    @PostMapping("/funds/debits")
    Result<AccountOperationVO> debit(@Valid @RequestBody DebitFundsDTO request);

    @PostMapping("/funds/reversals")
    Result<AccountOperationVO> reverse(@Valid @RequestBody ReverseFundsDTO request);

    @GetMapping("/operations/{operationId}")
    Result<AccountOperationVO> getOperation(@PathVariable String operationId);

    @PostMapping("/reservations")
    Result<ReservationVO> createReservation(@Valid @RequestBody CreateReservationDTO request);

    @PostMapping("/reservations/{reservationId}/settlements")
    Result<ReservationVO> settleReservation(
            @PathVariable UUID reservationId, @Valid @RequestBody SettleReservationDTO request);

    @PostMapping("/reservations/{reservationId}/releases")
    Result<ReservationVO> releaseReservation(
            @PathVariable UUID reservationId, @Valid @RequestBody ReleaseReservationDTO request);

    @GetMapping("/reservations/{reservationId}")
    Result<ReservationVO> getReservation(@PathVariable UUID reservationId);
}
