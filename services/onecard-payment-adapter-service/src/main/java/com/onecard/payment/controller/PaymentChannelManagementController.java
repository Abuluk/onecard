package com.onecard.payment.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.dto.PaymentChannelConfigurationDTO;
import com.onecard.payment.service.PaymentChannelConfigurationService;
import com.onecard.payment.vo.PaymentChannelConfigurationVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "支付渠道管理", description = "管理员维护已实现支付适配器的商户渠道配置。密钥通过支付服务运行环境提供，接口不会读取或返回密钥值。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/payments/v1/admin/channels")
@ConditionalOnProperty(name = {"onecard.payment.api.enabled", "onecard.payment.channel-management.enabled",
        "onecard.payment.db.enabled"}, havingValue = "true")
public class PaymentChannelManagementController {
    private final PaymentChannelConfigurationService channels;

    public PaymentChannelManagementController(PaymentChannelConfigurationService channels) {
        this.channels = channels;
    }

    @GetMapping
    @Operation(summary = "查询支付渠道配置", description = "返回运行时配置、适配器可用状态及密钥是否已在支付服务环境配置。密钥值不会返回。")
    public Result<List<PaymentChannelConfigurationVO>> list() {
        return Result.success(channels.list());
    }

    @PutMapping("/{channelId}")
    @Operation(summary = "保存支付渠道配置", description = "按渠道 ID 全量保存配置。新建时 revision 留空，更新时传入读取到的 revision。启用渠道前需在支付适配服务环境配置 Alipay Sandbox 密钥。")
    public Result<PaymentChannelConfigurationVO> save(
            @PathVariable @Size(min = 3, max = 64) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]*$")
                    String channelId,
            @Valid @RequestBody PaymentChannelConfigurationDTO request,
            JwtAuthenticationToken authentication) {
        String actor = authentication.getToken().getSubject();
        if (actor == null || actor.isBlank()) {
            throw new BizException("ACCESS_DENIED", "Authenticated administrator subject is missing");
        }
        return Result.success(channels.save(channelId, request, actor));
    }
}
