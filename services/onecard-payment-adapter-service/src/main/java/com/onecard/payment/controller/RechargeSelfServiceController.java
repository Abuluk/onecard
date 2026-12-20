package com.onecard.payment.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentIntentDTO;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.dto.CreateRechargeOrderDTO;
import com.onecard.payment.entity.PaymentIntent;
import com.onecard.payment.service.PaymentIntentService;
import com.onecard.payment.vo.RechargeOptionVO;
import com.onecard.payment.vo.RechargeOrderPageVO;
import com.onecard.payment.vo.RechargeOrderVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "我的充值", description = "持卡人创建和查询绑定账户的充值订单。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/payments/v1/me/recharge-orders")
public class RechargeSelfServiceController {
    private static final String ALIPAY_PRECREATE_PRODUCT = "ALIPAY_PRECREATE";

    private final PaymentIntentService payments;
    private final PaymentChannelRegistry channels;
    private final Clock clock;

    @Autowired
    public RechargeSelfServiceController(PaymentIntentService payments, PaymentChannelRegistry channels) {
        this(payments, channels, Clock.systemUTC());
    }

    RechargeSelfServiceController(PaymentIntentService payments, PaymentChannelRegistry channels, Clock clock) {
        this.payments = payments;
        this.channels = channels;
        this.clock = clock;
    }

    @GetMapping("/options")
    @Operation(summary = "查询可用充值渠道", description = "只返回已启用且支持扫码预下单的支付渠道。")
    public Result<List<RechargeOptionVO>> options() {
        List<RechargeOptionVO> result = channels.profiles().values().stream()
                .filter(PaymentChannelProfile::enabled)
                .filter(profile -> ALIPAY_PRECREATE_PRODUCT.equals(profile.product()))
                .map(profile -> new RechargeOptionVO(
                        profile.channelId(), profile.provider().name(), profile.environment().name()))
                .toList();
        return Result.success(result);
    }

    @PostMapping
    @Operation(
            summary = "创建我的充值订单",
            description = "账户从已验证 Access Token 的 sub 获取。operationId 在同一请求重试时必须保持不变。到账状态由渠道回调和服务端账务结果确认。")
    public Result<RechargeOrderVO> create(
            @Valid @RequestBody CreateRechargeOrderDTO request,
            JwtAuthenticationToken authentication) {
        UUID accountId = accountId(authentication);
        PaymentChannelProfile profile = channels.requireEnabled(request.channelId());
        if (!ALIPAY_PRECREATE_PRODUCT.equals(profile.product())) {
            throw new BizException("RECHARGE_CHANNEL_UNSUPPORTED", "Selected channel does not support recharge pre-create");
        }
        var now = clock.instant();
        PaymentIntent payment = payments.create(new PaymentIntentDTO(
                request.operationId(), accountId, request.amount(), PaymentCreditCurrency.CNY,
                profile.channelId(), request.operationId(), now.plus(Duration.ofMinutes(15))));
        return Result.success(toView(payment));
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "查询我的充值订单", description = "只返回 sub 所属账户创建的订单状态。")
    public Result<RechargeOrderVO> get(
            @PathVariable UUID orderId,
            JwtAuthenticationToken authentication) {
        UUID accountId = accountId(authentication);
        PaymentIntent payment = payments.get(orderId);
        if (!accountId.equals(payment.accountId())) {
            throw new BizException("NOT_FOUND", "Recharge order was not found");
        }
        return Result.success(toView(payment));
    }

    @GetMapping
    @Operation(summary = "分页查询我的充值订单", description = "按 Access Token 的 sub 只返回所属账户的充值订单，包括待支付和失败订单。")
    public Result<RechargeOrderPageVO> list(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            JwtAuthenticationToken authentication) {
        UUID accountId = accountId(authentication);
        List<RechargeOrderVO> items = payments.listByAccountId(accountId, page, size).stream()
                .map(RechargeSelfServiceController::toView)
                .toList();
        return Result.success(new RechargeOrderPageVO(items, page, size, payments.countByAccountId(accountId)));
    }

    @PostMapping("/{orderId}/refresh")
    @Operation(summary = "刷新我的充值订单状态", description = "确认订单归属后主动向支付宝沙箱查询最新状态。订单状态未知时可以重试。")
    public Result<RechargeOrderVO> refresh(
            @PathVariable UUID orderId,
            JwtAuthenticationToken authentication) {
        UUID accountId = accountId(authentication);
        PaymentIntent payment = payments.get(orderId);
        if (!accountId.equals(payment.accountId())) {
            throw new BizException("NOT_FOUND", "Recharge order was not found");
        }
        return Result.success(toView(payments.queryProviderState(orderId)));
    }

    @PostMapping("/{orderId}/qr-code")
    @Operation(summary = "恢复支付宝付款二维码", description = "仅用于二维码尚未返回的待支付预下单。使用相同 merchant_order_no 重试支付宝预下单，不会新建平台订单或更改订单金额。")
    public Result<RechargeOrderVO> refreshQrCode(
            @PathVariable UUID orderId,
            JwtAuthenticationToken authentication) {
        UUID accountId = accountId(authentication);
        PaymentIntent payment = payments.get(orderId);
        if (!accountId.equals(payment.accountId())) {
            throw new BizException("NOT_FOUND", "Recharge order was not found");
        }
        return Result.success(toView(payments.refreshPrecreatePayload(orderId)));
    }

    private static UUID accountId(JwtAuthenticationToken authentication) {
        try {
            return UUID.fromString(authentication.getToken().getSubject());
        } catch (IllegalArgumentException exception) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
    }

    private static RechargeOrderVO toView(PaymentIntent payment) {
        return new RechargeOrderVO(payment.paymentId(), payment.operationId(), payment.amount().toPlainString(),
                payment.currency().name(), payment.channelId(), payment.platformStatus(), payment.channelStatus(),
                payment.accountStatus(), payment.paymentPayload(), payment.expiresAt(), payment.updatedAt());
    }
}
