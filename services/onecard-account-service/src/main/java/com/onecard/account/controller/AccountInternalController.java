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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(
        name = "账户与卡务",
        description = "账户服务内部接口。由授权的业务服务或管理服务调用，完成账户、卡介质、资金操作和预留金管理。资金写操作使用请求中的 operationId 保证幂等，超时后使用同一标识查询结果。")
@RequestMapping("/api/account/internal/v1")
@Validated
public class AccountInternalController {

    private final AccountDomainService accountService;

    public AccountInternalController(AccountDomainService accountService) {
        this.accountService = accountService;
    }

    @PostMapping("/accounts")
    @Operation(
            summary = "创建账户",
            description = "用途：为持卡人建立账户。使用：提交 CreateAccountDTO，保存返回的 accountId 供绑卡、查询余额和资金操作使用。仅允许授权服务身份调用。")
    public ResponseEntity<Result<AccountVO>> createAccount(@Valid @RequestBody CreateAccountDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(accountService.createAccount(request, caller())));
    }

    @GetMapping("/accounts/{accountId}")
    @Operation(
            summary = "查询账户",
            description = "用途：读取账户基本信息及当前状态。使用：传入创建账户或既有业务记录中的 accountId。")
    public Result<AccountVO> getAccount(@PathVariable UUID accountId) {
        return Result.success(accountService.getAccount(accountId));
    }

    @GetMapping("/accounts/{accountId}/balance")
    @Operation(
            summary = "查询账户余额",
            description = "用途：读取指定账户余额信息。使用：传入 accountId 查询当前余额，消费前的扣款校验仍由账户服务在资金写操作中完成。")
    public Result<AccountBalanceVO> getBalance(@PathVariable UUID accountId) {
        return Result.success(accountService.getBalance(accountId));
    }

    @PatchMapping("/accounts/{accountId}/status")
    @Operation(
            summary = "变更账户状态",
            description = "用途：冻结、恢复或按状态策略调整账户。使用：传入 accountId 和 ChangeAccountStatusDTO，原因及目标状态以请求模型校验规则为准。")
    public Result<AccountVO> changeAccountStatus(
            @PathVariable UUID accountId, @Valid @RequestBody ChangeAccountStatusDTO request) {
        return Result.success(accountService.changeAccountStatus(accountId, request, caller()));
    }

    @PostMapping("/cards")
    @Operation(
            summary = "登记卡片",
            description = "用途：登记一张可关联到账户的卡介质。使用：提交 RegisterCardDTO，使用响应中的 cardId 进行绑定或状态管理。")
    public ResponseEntity<Result<CardVO>> registerCard(@Valid @RequestBody RegisterCardDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(accountService.registerCard(request, caller())));
    }

    @GetMapping("/cards/{cardId}")
    @Operation(
            summary = "查询卡片",
            description = "用途：读取卡片信息及状态。使用：传入登记卡片时返回的 cardId。")
    public Result<CardVO> getCard(@PathVariable UUID cardId) {
        return Result.success(accountService.getCard(cardId));
    }

    @PatchMapping("/cards/{cardId}/status")
    @Operation(
            summary = "变更卡片状态",
            description = "用途：冻结、恢复或调整卡片状态。使用：传入 cardId 和 ChangeCardStatusDTO，消费时账户服务会根据卡片状态决定是否允许扣款。")
    public Result<CardVO> changeCardStatus(
            @PathVariable UUID cardId, @Valid @RequestBody ChangeCardStatusDTO request) {
        return Result.success(accountService.changeCardStatus(cardId, request, caller()));
    }

    @PutMapping("/accounts/{accountId}/cards/{cardId}")
    @Operation(
            summary = "绑定卡片到账户",
            description = "用途：建立账户与卡片的关联。使用：传入 accountId、cardId 和 BindCardDTO。重复绑定及已绑定关系按账户服务的幂等规则处理。")
    public Result<CardVO> bindCard(
            @PathVariable UUID accountId, @PathVariable UUID cardId, @Valid @RequestBody BindCardDTO request) {
        return Result.success(accountService.bindCard(accountId, cardId, request, caller()));
    }

    @DeleteMapping("/accounts/{accountId}/cards/{cardId}")
    @Operation(
            summary = "解除账户与卡片绑定",
            description = "用途：解除指定账户和卡片的关联。使用：在查询参数中传 operationId 和 reason。operationId 用于幂等和审计，重试时保持不变。")
    public Result<Void> unbindCard(
            @PathVariable UUID accountId,
            @PathVariable UUID cardId,
            @NotBlank @Size(max = 128) @RequestParam String operationId,
            @NotBlank @Size(max = 256) @RequestParam String reason) {
        accountService.unbindCard(accountId, cardId, operationId, reason, caller());
        return Result.success(null);
    }

    @PostMapping("/funds/credits")
    @Operation(
            summary = "账户入账",
            description = "用途：将资金记入账户并生成账本操作。使用：提交 CreditFundsDTO，operationId 必须对同一业务操作保持稳定。渠道充值通常由支付适配服务在确认成功后调用。")
    public Result<AccountOperationVO> credit(@Valid @RequestBody CreditFundsDTO request) {
        return Result.success(accountService.credit(request, caller()));
    }

    @PostMapping("/funds/debits")
    @Operation(
            summary = "账户扣款",
            description = "用途：执行账户扣款并生成账本分录。使用：提交 DebitFundsDTO，需提供账户、卡片、金额和业务来源。消费流程通常由交易服务编排调用，不建议终端直接调用。")
    public Result<AccountOperationVO> debit(@Valid @RequestBody DebitFundsDTO request) {
        return Result.success(accountService.debit(request, caller()));
    }

    @PostMapping("/funds/debit-commands")
    @Operation(
            summary = "提交幂等扣款命令",
            description = "用途：以可查询的命令状态执行扣款，便于交易服务处理调用超时或结果未知。使用：先扣可用余额；设备请求可提供 reservationId、deviceId 和 tokenVersion，账户只允许继续扣减当前卡片与终端匹配的有效预留。提交 DebitFundsDTO 后保存 operationId；不确定结果时先查询本接口对应的命令状态，再用相同 operationId 重试。")
    public Result<DebitCommandVO> submitDebitCommand(@Valid @RequestBody DebitFundsDTO request) {
        return Result.success(accountService.debitCommand(request, caller()));
    }

    @GetMapping("/funds/debit-commands/{operationId}")
    @Operation(
            summary = "查询扣款命令",
            description = "用途：确认一次扣款命令是否已入账、拒绝或仍待处理。使用：传入提交扣款时使用的 operationId，适用于超时后的结果确认。")
    public Result<DebitCommandVO> getDebitCommand(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(accountService.getDebitCommand(operationId));
    }

    @PostMapping("/funds/reversals")
    @Operation(
            summary = "冲正账户操作",
            description = "用途：对符合冲正规则的既有账户操作执行反向账务处理。使用：提交 ReverseFundsDTO，必须关联原操作并提供新的幂等 operationId。")
    public Result<AccountOperationVO> reverse(@Valid @RequestBody ReverseFundsDTO request) {
        return Result.success(accountService.reverse(request, caller()));
    }

    @PostMapping("/funds/credit-reversals")
    @Operation(
            summary = "冲正充值入账",
            description = "用途：撤销指定充值入账并生成冲正账本记录。使用：提交 ReverseCreditFundsDTO，关联原充值及支付业务标识，并使用稳定的冲正 operationId。")
    public Result<AccountOperationVO> reverseCredit(@Valid @RequestBody ReverseCreditFundsDTO request) {
        return Result.success(accountService.reverseCredit(request, caller()));
    }

    @GetMapping("/operations/{operationId}")
    @Operation(
            summary = "查询账户操作",
            description = "用途：查询一笔入账、扣款或冲正操作的最终状态和账本关联。使用：传入写操作的 operationId，尤其用于写请求超时后的结果确认。")
    public Result<AccountOperationVO> getOperation(@PathVariable String operationId) {
        return Result.success(accountService.getOperation(operationId));
    }

    @PostMapping("/reservations")
    @Operation(
            summary = "创建资金预留",
            description = "用途：暂时占用账户可用资金，供后续结算或释放。使用：提交 CreateReservationDTO，并保存返回的 reservationId。预留本身不代表最终消费入账。")
    public Result<ReservationVO> createReservation(@Valid @RequestBody CreateReservationDTO request) {
        return Result.success(accountService.createReservation(request, caller()));
    }

    @PostMapping("/reservations/{reservationId}/settlements")
    @Operation(
            summary = "结算资金预留",
            description = "用途：将已预留资金按实际金额结算。使用：传入 reservationId 和 SettleReservationDTO，仅对尚可结算的预留执行。")
    public Result<ReservationVO> settleReservation(
            @PathVariable UUID reservationId, @Valid @RequestBody SettleReservationDTO request) {
        return Result.success(accountService.settleReservation(reservationId, request, caller()));
    }

    @PostMapping("/reservations/{reservationId}/releases")
    @Operation(
            summary = "释放资金预留",
            description = "用途：取消未结算的资金预留并恢复可用余额。使用：传入 reservationId 和 ReleaseReservationDTO，重复提交应沿用原 operationId。")
    public Result<ReservationVO> releaseReservation(
            @PathVariable UUID reservationId, @Valid @RequestBody ReleaseReservationDTO request) {
        return Result.success(accountService.releaseReservation(reservationId, request, caller()));
    }

    @GetMapping("/reservations/{reservationId}")
    @Operation(
            summary = "查询资金预留",
            description = "用途：读取预留、结算或释放状态。使用：传入创建预留时返回的 reservationId。")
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
