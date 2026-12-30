package com.onecard.payment.controller;

import com.onecard.common.result.Result;
import com.onecard.payment.dto.AdminCreatePaymentRefundDTO;
import com.onecard.payment.dto.AdminPaymentRefundQuery;
import com.onecard.payment.dto.AdminRefundablePaymentQuery;
import com.onecard.payment.service.PaymentAdminService;
import com.onecard.payment.vo.AdminPaymentRefundPageVO;
import com.onecard.payment.vo.AdminPaymentRefundVO;
import com.onecard.payment.vo.AdminClosureRefundQuoteVO;
import com.onecard.payment.vo.AdminPaymentSummaryVO;
import com.onecard.payment.vo.AdminRefundablePaymentPageVO;
import com.onecard.payment.vo.PaymentAdminAuditPageVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "支付退款与运营汇总", description = "管理员按原支付渠道处理充值退款，并查询支付服务汇总和支付操作审计。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/payments/v1/admin")
public class PaymentAdminController {
    private final PaymentAdminService service;

    public PaymentAdminController(PaymentAdminService service) {
        this.service = service;
    }

    @GetMapping("/refunds")
    @Operation(summary = "分页查询充值退款", description = "退款列表包含渠道退款状态和账户冲正状态，用于处理结果追踪。")
    public Result<AdminPaymentRefundPageVO> refunds(@Valid @ParameterObject @ModelAttribute AdminPaymentRefundQuery query) {
        return Result.success(service.listRefunds(query));
    }

    @GetMapping("/payments")
    @Operation(summary = "分页查询可退款充值", description = "只返回支付成功、账户入账完成且仍有可退金额的充值。发起退款时仍会在事务内重新校验累计退款金额。")
    public Result<AdminRefundablePaymentPageVO> refundablePayments(
            @RequestParam(required = false) @jakarta.validation.constraints.Size(max = 128) String search,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(service.listRefundablePayments(new AdminRefundablePaymentQuery(search, page, size)));
    }

    @PostMapping("/refunds")
    @Operation(summary = "发起充值原路退款", description = "仅可退已支付且已入账的充值。refundRequestNo 必须在同一退款请求重试时保持不变，服务端校验累计金额、调用原支付渠道并冲正账户入账。")
    public Result<AdminPaymentRefundVO> createRefund(
            @Valid @RequestBody AdminCreatePaymentRefundDTO request, JwtAuthenticationToken authentication) {
        return Result.success(service.createRefund(request, actor(authentication)));
    }

    @PostMapping("/refunds/{refundId}/refresh")
    @Operation(summary = "刷新充值退款状态", description = "查询渠道退款状态并收敛账户冲正结果。")
    public Result<AdminPaymentRefundVO> refreshRefund(
            @PathVariable UUID refundId, JwtAuthenticationToken authentication) {
        return Result.success(service.refreshRefund(refundId, actor(authentication)));
    }

    @GetMapping("/closure-refunds/{paymentId}/quote")
    @Operation(summary = "查询销户原单退款上限", description = "上限取原单未使用资金与支付渠道剩余可退金额的较小值。")
    public Result<AdminClosureRefundQuoteVO> closureRefundQuote(@PathVariable UUID paymentId) {
        return Result.success(service.closureRefundQuote(paymentId));
    }

    @PostMapping("/closure-refunds")
    @Operation(summary = "按原单剩余资金发起销户退款",
            description = "发起渠道退款前核对并锁定原单未使用资金。重复提交复用 refundRequestNo。")
    public Result<AdminPaymentRefundVO> createClosureRefund(
            @Valid @RequestBody AdminCreatePaymentRefundDTO request, JwtAuthenticationToken authentication) {
        return Result.success(service.createClosureRefund(request, actor(authentication)));
    }

    @GetMapping("/summary")
    @Operation(summary = "查询今日支付汇总", description = "按 UTC 日期统计成功支付金额、笔数和待收敛退款。")
    public Result<AdminPaymentSummaryVO> summary() {
        return Result.success(service.summary());
    }

    @GetMapping("/audit-records")
    @Operation(summary = "分页查询支付管理记录", description = "查询支付渠道维护、退款发起和状态刷新操作。")
    public Result<PaymentAdminAuditPageVO> audit(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(service.audit(page, size));
    }

    private static String actor(JwtAuthenticationToken authentication) {
        return "user:" + authentication.getToken().getSubject();
    }
}
