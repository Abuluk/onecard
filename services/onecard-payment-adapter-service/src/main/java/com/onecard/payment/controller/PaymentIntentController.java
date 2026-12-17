package com.onecard.payment.controller;

import com.onecard.clearing.api.ClearingServiceClient;
import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationImportVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentIntentDTO;
import com.onecard.payment.api.dto.PaymentIntentVO;
import com.onecard.payment.api.dto.PaymentRefundDTO;
import com.onecard.payment.api.dto.PaymentRefundVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotPageVO;
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotQuery;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import com.onecard.payment.service.PaymentIntentService;
import com.onecard.payment.service.PaymentRefundService;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "支付与退款",
        description = "支付适配服务内部管理接口。创建支付意图后由已配置渠道处理，渠道回调确认支付结果，退款和账户入账状态分别跟踪。该接口组受 onecard.payment.api.enabled 配置控制。")
@Validated
@RequestMapping("/api/payment-adapter/internal/v1")
@ConditionalOnProperty(name = "onecard.payment.api.enabled", havingValue = "true")
public class PaymentIntentController {
    private final PaymentIntentService payments;
    private final PaymentRefundService refunds;
    private final ClearingServiceClient clearing;

    public PaymentIntentController(PaymentIntentService payments, PaymentRefundService refunds,
            ClearingServiceClient clearing) {
        this.payments = payments;
        this.refunds = refunds;
        this.clearing = clearing;
    }

    @PostMapping("/payments")
    @Operation(
            summary = "创建支付意图",
            description = "用途：为账户充值或其他已支持场景创建支付渠道交易。使用：提交 PaymentIntentDTO，保存 paymentId 和 operationId。后续通过查询接口确认渠道和账户处理状态，重复请求应沿用同一业务标识。")
    public Result<PaymentIntentVO> create(@Valid @RequestBody PaymentIntentDTO request) {
        return Result.success(toResponse(payments.create(request)));
    }

    @GetMapping("/payments/{paymentId}")
    @Operation(
            summary = "查询支付意图",
            description = "用途：读取平台支付状态、渠道状态、账户入账状态和关联信息。使用：传入创建时返回的 paymentId。")
    public Result<PaymentIntentVO> get(@PathVariable UUID paymentId) {
        return Result.success(toResponse(payments.get(paymentId)));
    }

    @GetMapping("/payments/{paymentId}/query")
    @Operation(
            summary = "向渠道查询支付状态",
            description = "用途：主动查询支付渠道的最新交易状态并更新本地支付记录。使用：支付回调延迟或结果未知时调用，再查询支付意图确认收敛状态。渠道查询能力取决于对应渠道配置。")
    public Result<PaymentIntentVO> queryProviderState(@PathVariable UUID paymentId) {
        return Result.success(toResponse(payments.queryProviderState(paymentId)));
    }

    @GetMapping("/reconciliation/snapshots")
    @Operation(summary = "查询支付和退款对账快照",
            description = "用途：向清结算服务提供支付、退款的只读来源快照。使用：按更新时间范围分页读取，后续页沿用响应游标。该接口不触发退款或资金操作，需要 onecard.payment.reconciliation.read scope 和允许的服务身份。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<PaymentReconciliationSnapshotPageVO> reconciliationSnapshots(
            @Valid @ParameterObject @ModelAttribute PaymentReconciliationSnapshotQuery query) {
        return Result.success(payments.reconciliationSnapshots(query));
    }

    @PostMapping("/payments/{paymentId}/close")
    @Operation(
            summary = "关闭支付意图",
            description = "用途：关闭仍可关闭的支付意图，阻止后续继续支付。使用：传入 paymentId。调用前应先查询状态，渠道已成功或结果未知时需先查单，避免错误关闭真实成功的支付。")
    public Result<PaymentIntentVO> close(@PathVariable UUID paymentId) {
        return Result.success(toResponse(payments.close(paymentId)));
    }

    @PostMapping("/payments/{paymentId}/refunds")
    @Operation(
            summary = "申请支付退款",
            description = "用途：对已支付订单发起全额或部分退款。使用：路径 paymentId 必须与 PaymentRefundDTO.paymentId 相同，refundRequestNo 应在同一退款请求重试时保持不变。提交后使用退款查询接口跟踪渠道和账户冲正状态。")
    public Result<PaymentRefundVO> refund(@PathVariable UUID paymentId, @Valid @RequestBody PaymentRefundDTO request) {
        if (!paymentId.equals(request.paymentId())) throw new BizException("REFUND_PAYMENT_MISMATCH", "Refund path and body payment identifiers differ");
        return Result.success(toResponse(refunds.create(request)));
    }

    @GetMapping("/refunds/{refundId}")
    @Operation(
            summary = "查询退款状态",
            description = "用途：读取退款渠道处理状态及账户冲正结果。使用：传入申请退款时返回的 refundId；渠道处理中或结果未知时可重复查询。")
    public Result<PaymentRefundVO> getRefund(@PathVariable UUID refundId) {
        return Result.success(toResponse(refunds.get(refundId)));
    }

    @PostMapping("/reconciliation/imports")
    @Operation(summary = "注册支付渠道账单导入",
            description = "用途：在清结算服务登记一次支付渠道账单导入批次。使用：提交来源范围、业务日和文件摘要等 ReconciliationImportDTO 字段，再由清结算流程上传/处理文件。固定来源范围及文件摘要用于幂等识别，需要 onecard.payment.intent.manage scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationImportVO> registerImport(@Valid @RequestBody ReconciliationImportDTO request) {
        Result<ReconciliationImportVO> result = clearing.registerImport(request);
        if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
            return Result.failure(result == null || result.code() == null ? "CLEARING_UNAVAILABLE" : result.code(),
                    "Reconciliation import could not be registered");
        }
        return result;
    }

    private static PaymentIntentVO toResponse(PaymentIntent value) {
        return new PaymentIntentVO(value.paymentId(), value.operationId(), value.accountId(),
                value.amount().toPlainString(), value.currency(), value.channelId(), value.merchantOrderNo(),
                value.channelOrderNo(), value.platformStatus(), value.channelStatus(), value.accountStatus(),
                value.refundStatus(), value.clearingStatus(), value.accountJournalId(), value.failureCode(),
                value.createdAt(), value.updatedAt(), value.paymentPayload());
    }

    private static PaymentRefundVO toResponse(PaymentRefund value) {
        return new PaymentRefundVO(value.refundId(), value.paymentId(), value.refundRequestNo(),
                value.amount().toPlainString(), value.currency(), value.refundStatus(), value.accountStatus(),
                value.channelRefundNo(), value.failureCode(), value.createdAt(), value.updatedAt());
    }
}
