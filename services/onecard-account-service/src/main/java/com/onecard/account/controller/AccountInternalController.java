package com.onecard.account.controller;

import com.onecard.account.service.AccountDomainService;
import com.onecard.account.api.dto.AccountBalanceVO;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.AccountVO;
import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.CardVO;
import com.onecard.account.api.dto.ChangeAccountStatusDTO;
import com.onecard.account.api.dto.ChangeCardStatusDTO;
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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

@RestController
@RequestMapping("/api/account/internal/v1")
@Validated
public class AccountInternalController {

    private final AccountDomainService accountService;

    public AccountInternalController(AccountDomainService accountService) {
        this.accountService = accountService;
    }

    @PostMapping("/accounts")
    public ResponseEntity<Result<AccountVO>> createAccount(@Valid @RequestBody CreateAccountDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(accountService.createAccount(request, caller())));
    }

    @GetMapping("/accounts/{accountId}")
    public Result<AccountVO> getAccount(@PathVariable UUID accountId) {
        return Result.success(accountService.getAccount(accountId));
    }

    @GetMapping("/accounts/{accountId}/balance")
    public Result<AccountBalanceVO> getBalance(@PathVariable UUID accountId) {
        return Result.success(accountService.getBalance(accountId));
    }

    @PatchMapping("/accounts/{accountId}/status")
    public Result<AccountVO> changeAccountStatus(
            @PathVariable UUID accountId, @Valid @RequestBody ChangeAccountStatusDTO request) {
        return Result.success(accountService.changeAccountStatus(accountId, request, caller()));
    }

    @PostMapping("/cards")
    public ResponseEntity<Result<CardVO>> registerCard(@Valid @RequestBody RegisterCardDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(accountService.registerCard(request, caller())));
    }

    @GetMapping("/cards/{cardId}")
    public Result<CardVO> getCard(@PathVariable UUID cardId) {
        return Result.success(accountService.getCard(cardId));
    }

    @PatchMapping("/cards/{cardId}/status")
    public Result<CardVO> changeCardStatus(
            @PathVariable UUID cardId, @Valid @RequestBody ChangeCardStatusDTO request) {
        return Result.success(accountService.changeCardStatus(cardId, request, caller()));
    }

    @PutMapping("/accounts/{accountId}/cards/{cardId}")
    public Result<CardVO> bindCard(
            @PathVariable UUID accountId, @PathVariable UUID cardId, @Valid @RequestBody BindCardDTO request) {
        return Result.success(accountService.bindCard(accountId, cardId, request, caller()));
    }

    @DeleteMapping("/accounts/{accountId}/cards/{cardId}")
    public Result<Void> unbindCard(
            @PathVariable UUID accountId,
            @PathVariable UUID cardId,
            @NotBlank @Size(max = 128) @RequestParam String operationId,
            @NotBlank @Size(max = 256) @RequestParam String reason) {
        accountService.unbindCard(accountId, cardId, operationId, reason, caller());
        return Result.success(null);
    }

    @PostMapping("/funds/credits")
    public Result<AccountOperationVO> credit(@Valid @RequestBody CreditFundsDTO request) {
        return Result.success(accountService.credit(request, caller()));
    }

    @PostMapping("/funds/debits")
    public Result<AccountOperationVO> debit(@Valid @RequestBody DebitFundsDTO request) {
        return Result.success(accountService.debit(request, caller()));
    }

    @PostMapping("/funds/debit-commands")
    public Result<DebitCommandVO> submitDebitCommand(@Valid @RequestBody DebitFundsDTO request) {
        return Result.success(accountService.debitCommand(request, caller()));
    }

    @GetMapping("/funds/debit-commands/{operationId}")
    public Result<DebitCommandVO> getDebitCommand(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(accountService.getDebitCommand(operationId));
    }

    @PostMapping("/funds/reversals")
    public Result<AccountOperationVO> reverse(@Valid @RequestBody ReverseFundsDTO request) {
        return Result.success(accountService.reverse(request, caller()));
    }

    @PostMapping("/funds/credit-reversals")
    public Result<AccountOperationVO> reverseCredit(@Valid @RequestBody ReverseCreditFundsDTO request) {
        return Result.success(accountService.reverseCredit(request, caller()));
    }

    @GetMapping("/operations/{operationId}")
    public Result<AccountOperationVO> getOperation(@PathVariable String operationId) {
        return Result.success(accountService.getOperation(operationId));
    }

    @PostMapping("/reservations")
    public Result<ReservationVO> createReservation(@Valid @RequestBody CreateReservationDTO request) {
        return Result.success(accountService.createReservation(request, caller()));
    }

    @PostMapping("/reservations/{reservationId}/settlements")
    public Result<ReservationVO> settleReservation(
            @PathVariable UUID reservationId, @Valid @RequestBody SettleReservationDTO request) {
        return Result.success(accountService.settleReservation(reservationId, request, caller()));
    }

    @PostMapping("/reservations/{reservationId}/releases")
    public Result<ReservationVO> releaseReservation(
            @PathVariable UUID reservationId, @Valid @RequestBody ReleaseReservationDTO request) {
        return Result.success(accountService.releaseReservation(reservationId, request, caller()));
    }

    @GetMapping("/reservations/{reservationId}")
    public Result<ReservationVO> getReservation(@PathVariable UUID reservationId) {
        return Result.success(accountService.getReservation(reservationId));
    }

    private static String caller() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String caller = jwtAuthentication.getToken().getClaimAsString("azp");
            if (caller != null && !caller.isBlank()) return caller;
        }
        throw new IllegalStateException("Authenticated service caller is missing from the request context");
    }
}
