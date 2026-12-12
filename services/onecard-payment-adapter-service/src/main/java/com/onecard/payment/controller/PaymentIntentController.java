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
import com.onecard.payment.api.dto.PaymentReconciliationSnapshotVO;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.entity.PaymentRefund;
import com.onecard.payment.service.PaymentIntentService;
import com.onecard.payment.service.PaymentRefundService;
import jakarta.validation.Valid;
import java.util.UUID;
import java.time.Instant;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

@RestController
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
    public Result<PaymentIntentVO> create(@Valid @RequestBody PaymentIntentDTO request) {
        return Result.success(toResponse(payments.create(request)));
    }

    @GetMapping("/payments/{paymentId}")
    public Result<PaymentIntentVO> get(@PathVariable UUID paymentId) {
        return Result.success(toResponse(payments.get(paymentId)));
    }

    @GetMapping("/payments/{paymentId}/query")
    public Result<PaymentIntentVO> queryProviderState(@PathVariable UUID paymentId) {
        return Result.success(toResponse(payments.queryProviderState(paymentId)));
    }

    @GetMapping("/reconciliation/snapshots")
    public Result<List<PaymentReconciliationSnapshotVO>> reconciliationSnapshots(@RequestParam String channelId,
            @RequestParam Instant from, @RequestParam Instant to) {
        return Result.success(payments.reconciliationSnapshots(channelId, from, to));
    }

    @PostMapping("/payments/{paymentId}/close")
    public Result<PaymentIntentVO> close(@PathVariable UUID paymentId) {
        return Result.success(toResponse(payments.close(paymentId)));
    }

    @PostMapping("/payments/{paymentId}/refunds")
    public Result<PaymentRefundVO> refund(@PathVariable UUID paymentId, @Valid @RequestBody PaymentRefundDTO request) {
        if (!paymentId.equals(request.paymentId())) throw new BizException("REFUND_PAYMENT_MISMATCH", "Refund path and body payment identifiers differ");
        return Result.success(toResponse(refunds.create(request)));
    }

    @GetMapping("/refunds/{refundId}")
    public Result<PaymentRefundVO> getRefund(@PathVariable UUID refundId) {
        return Result.success(toResponse(refunds.get(refundId)));
    }

    @PostMapping("/reconciliation/imports")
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
