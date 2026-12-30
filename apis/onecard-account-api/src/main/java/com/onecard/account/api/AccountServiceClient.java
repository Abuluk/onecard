package com.onecard.account.api;

import com.onecard.account.api.dto.AccountBalanceVO;
import com.onecard.account.api.dto.AccountJournalSnapshotPageVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.AccountPostedSpendingQuery;
import com.onecard.account.api.dto.AccountPostedSpendingVO;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.CardVO;
import com.onecard.account.api.dto.ChangeAccountStatusDTO;
import com.onecard.account.api.dto.ChangeCardStatusDTO;
import com.onecard.account.api.dto.ClosureRefundLimitVO;
import com.onecard.account.api.dto.ClosureRefundPreparationVO;
import com.onecard.account.api.dto.PrepareClosureRefundDTO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.account.api.dto.DebitCommandVO;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.account.api.dto.ReverseFundsDTO;
import com.onecard.account.api.dto.ReverseCreditFundsDTO;
import com.onecard.account.api.dto.SettleReservationDTO;

import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.SpringQueryMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "onecard-account-service", path = "/api/account/internal/v1", fallbackFactory = AccountServiceFallbackFactory.class)
public interface AccountServiceClient {

    @PostMapping("/accounts")
    Result<AccountVO> createAccount(@Valid @RequestBody CreateAccountDTO request);

    @GetMapping("/accounts/{accountId}")
    Result<AccountVO> getAccount(@PathVariable UUID accountId);

    @GetMapping("/accounts/{accountId}/balance")
    Result<AccountBalanceVO> getAccountBalance(@PathVariable UUID accountId);

    @GetMapping("/accounts/{accountId}/closure-refunds/{paymentId}/limit")
    Result<ClosureRefundLimitVO> getClosureRefundLimit(@PathVariable UUID accountId, @PathVariable UUID paymentId);

    @PostMapping("/accounts/{accountId}/closure-refund-holds")
    Result<ClosureRefundPreparationVO> prepareClosureRefund(@PathVariable UUID accountId, @Valid @RequestBody PrepareClosureRefundDTO request);

    @DeleteMapping("/accounts/{accountId}/closure-refund-holds/{reversalOperationId}")
    Result<Void> releaseClosureRefund(@PathVariable UUID accountId, @PathVariable String reversalOperationId);

    @GetMapping("/accounts/{accountId}/posted-spending")
    Result<AccountPostedSpendingVO> getPostedSpending(@PathVariable UUID accountId,
            @Valid @SpringQueryMap AccountPostedSpendingQuery query);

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

    @PostMapping("/funds/debit-commands")
    Result<DebitCommandVO> submitDebitCommand(@Valid @RequestBody DebitFundsDTO request);

    @GetMapping("/funds/debit-commands/{operationId}")
    Result<DebitCommandVO> getDebitCommand(@PathVariable String operationId);

    @PostMapping("/funds/reversals")
    Result<AccountOperationVO> reverse(@Valid @RequestBody ReverseFundsDTO request);

    @PostMapping("/funds/credit-reversals")
    Result<AccountOperationVO> reverseCredit(@Valid @RequestBody ReverseCreditFundsDTO request);

    @GetMapping("/operations/{operationId}")
    Result<AccountOperationVO> getOperation(@PathVariable String operationId);

    @GetMapping("/reconciliation/journals")
    Result<AccountJournalSnapshotPageVO> findJournalSnapshots(
            @Valid @SpringQueryMap AccountJournalSnapshotQuery query);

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
