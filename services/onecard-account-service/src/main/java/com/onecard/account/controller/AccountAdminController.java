package com.onecard.account.controller;

import com.onecard.account.dto.AdminAccountQuery;
import com.onecard.account.dto.AdminCreateAccountDTO;
import com.onecard.account.dto.ChangeAdminAccountStatusDTO;
import com.onecard.account.dto.CreateAdminReservationDTO;
import com.onecard.account.dto.ReleaseAdminReservationDTO;
import com.onecard.account.dto.IssueAdminCardDTO;
import com.onecard.account.service.AccountAdminService;
import com.onecard.account.vo.AdminAccountPageVO;
import com.onecard.account.vo.AdminAccountSummaryVO;
import com.onecard.account.vo.AdminAccountVO;
import com.onecard.account.vo.AdminAuditPageVO;
import com.onecard.account.vo.AdminCardVO;
import com.onecard.account.vo.AdminIdentityCapabilitiesVO;
import com.onecard.account.vo.AdminReservationVO;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "管理员账户工作台", description = "管理员按页查询账户、查看汇总、开户及变更账户状态。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/account/v1/admin")
public class AccountAdminController {
    private final AccountAdminService service;

    public AccountAdminController(AccountAdminService service) {
        this.service = service;
    }

    @GetMapping("/accounts")
    @Operation(summary = "分页查询账户", description = "按账户标识、身份来源或外部身份编号检索。结果包含余额、卡片数量和账户状态。")
    public Result<AdminAccountPageVO> list(@Valid @ParameterObject @ModelAttribute AdminAccountQuery query) {
        return Result.success(service.list(query));
    }

    @GetMapping("/accounts/{accountId}")
    @Operation(summary = "查询账户详情", description = "按账户 UUID 返回账户余额、状态和关联卡片数量。")
    public Result<AdminAccountVO> get(@PathVariable UUID accountId) {
        return Result.success(service.get(accountId));
    }

    @GetMapping("/accounts/{accountId}/cards")
    @Operation(summary = "查询账户关联卡片", description = "为管理员核对账户卡片标识和状态。返回卡片 UUID、发卡方及状态，不返回凭证或卡片密钥。")
    public Result<List<AdminCardVO>> cards(@PathVariable UUID accountId) {
        return Result.success(service.cards(accountId));
    }

    @PostMapping("/accounts/{accountId}/cards")
    @Operation(summary = "为账户发放卡片", description = "登记一张卡并绑定到指定账户。opaqueToken 只用于建立服务端卡介质记录，不在响应中返回。网络重试时沿用 operationId 和 opaqueToken。")
    public ResponseEntity<Result<AdminCardVO>> issueCard(@PathVariable UUID accountId,
            @Valid @RequestBody IssueAdminCardDTO request, JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.issueCard(accountId, request, actor(authentication))));
    }

    @PostMapping("/accounts/{accountId}/reservations")
    @Operation(summary = "为终端创建资金预留", description = "为指定账户卡片和终端预留消费额度。预留会降低可用余额并增加预留余额，expiresAt 传 null 表示永久有效，使用稳定 operationId 保证重试幂等。")
    public ResponseEntity<Result<AdminReservationVO>> createReservation(@PathVariable UUID accountId,
            @Valid @RequestBody CreateAdminReservationDTO request, JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.createReservation(accountId, request, actor(authentication))));
    }

    @PostMapping("/reservations/{reservationId}/releases")
    @Operation(summary = "释放终端资金预留", description = "释放指定预留的金额并恢复可用余额。请求中的 operationId 应在网络重试时保持不变，reason 用于审计。")
    public Result<AdminReservationVO> releaseReservation(@PathVariable UUID reservationId,
            @Valid @RequestBody ReleaseAdminReservationDTO request, JwtAuthenticationToken authentication) {
        return Result.success(service.releaseReservation(reservationId, request, actor(authentication)));
    }

    @GetMapping("/summary")
    @Operation(summary = "查询账户运营汇总", description = "返回账户状态计数及可用余额汇总。")
    public Result<AdminAccountSummaryVO> summary() {
        return Result.success(service.summary());
    }

    @GetMapping("/identity-provisioning")
    @Operation(summary = "查询账户开通能力", description = "返回服务端是否配置了创建 Keycloak 用户所需的专用服务身份。")
    public Result<AdminIdentityCapabilitiesVO> identityCapabilities() {
        return Result.success(service.identityCapabilities());
    }

    @PostMapping("/accounts")
    @Operation(summary = "创建账户和登录身份", description = "先创建禁用状态的 Keycloak 用户，再按 Keycloak 用户 UUID 建立账户，成功后启用身份并要求首次登录修改临时密码。operationId 用于安全重试。")
    public ResponseEntity<Result<AdminAccountVO>> create(
            @Valid @RequestBody AdminCreateAccountDTO request, JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(service.create(request, actor(authentication))));
    }

    @PatchMapping("/accounts/{accountId}/status")
    @Operation(summary = "变更账户状态", description = "通过账户领域服务执行允许的状态转换，写入操作审计并使用 operationId 幂等。")
    public Result<AdminAccountVO> changeStatus(@PathVariable UUID accountId,
            @Valid @RequestBody ChangeAdminAccountStatusDTO request, JwtAuthenticationToken authentication) {
        return Result.success(service.changeStatus(accountId, request, actor(authentication)));
    }

    @GetMapping("/audit-records")
    @Operation(summary = "分页查询账户操作记录", description = "只返回账户服务已持久化的操作审计字段，不返回认证凭据。")
    public Result<AdminAuditPageVO> audit(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(service.audit(page, size));
    }

    private static String actor(JwtAuthenticationToken authentication) {
        return "user:" + authentication.getToken().getSubject();
    }
}
