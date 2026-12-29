package com.onecard.clearing.controller;

import com.onecard.clearing.dto.CreateVoucherSettlementBatchDTO;
import com.onecard.clearing.dto.RecordVoucherSettlementPaymentDTO;
import com.onecard.clearing.dto.VoucherSettlementBatchQuery;
import com.onecard.clearing.service.VoucherSettlementService;
import com.onecard.clearing.vo.VoucherSettlementBatchPageVO;
import com.onecard.clearing.vo.VoucherSettlementBatchVO;
import com.onecard.clearing.vo.VoucherSettlementItemPageVO;
import com.onecard.clearing.vo.VoucherSettlementPaymentVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
@Tag(name = "餐券商户应结", description = "按业务日生成可追溯的商户应结报表并记录财务线下付款凭证。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/clearing/v1/admin/voucher-settlements")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class VoucherSettlementAdminController {
    private final VoucherSettlementService settlements;

    public VoucherSettlementAdminController(VoucherSettlementService settlements) {
        this.settlements = settlements;
    }

    @GetMapping
    @Operation(summary = "查询餐券商户应结批次")
    public Result<VoucherSettlementBatchPageVO> list(
            @Valid @ParameterObject @ModelAttribute VoucherSettlementBatchQuery query) {
        return Result.success(settlements.list(query.businessDay(), query.page(), query.size()));
    }

    @PostMapping
    @Operation(summary = "生成餐券商户应结批次", description = "按 POS/车载终端核销额生成只读应结批次。复核批次须传 supersedesBatchId 和 recheckReason。")
    public ResponseEntity<Result<VoucherSettlementBatchVO>> create(
            @Valid @RequestBody CreateVoucherSettlementBatchDTO request, JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(settlements.create(request, actor(authentication))));
    }

    @GetMapping("/{batchId}/items")
    @Operation(summary = "查询商户窗口应结明细")
    public Result<VoucherSettlementItemPageVO> items(@PathVariable UUID batchId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(settlements.items(batchId, page, size));
    }

    @GetMapping("/{batchId}/payments")
    @Operation(summary = "查询线下付款凭证")
    public Result<List<VoucherSettlementPaymentVO>> payments(@PathVariable UUID batchId) {
        return Result.success(settlements.payments(batchId));
    }

    @PostMapping("/items/{itemId}/payments")
    @Operation(summary = "登记线下付款凭证", description = "仅登记财务已在线下完成的付款凭据，不调用银行或支付渠道。")
    public ResponseEntity<Result<VoucherSettlementPaymentVO>> recordPayment(@PathVariable UUID itemId,
            @Valid @RequestBody RecordVoucherSettlementPaymentDTO request,
            JwtAuthenticationToken authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.success(settlements.recordPayment(itemId, request, actor(authentication))));
    }

    private static String actor(JwtAuthenticationToken authentication) {
        String subject = authentication.getToken().getSubject();
        if (subject == null || subject.isBlank()) {
            throw new BizException("ACCESS_DENIED", "Authenticated administrator subject is missing");
        }
        return subject;
    }
}
