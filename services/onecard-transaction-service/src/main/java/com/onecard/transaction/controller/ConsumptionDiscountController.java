package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.dto.ChangeConsumptionDiscountStatusDTO;
import com.onecard.transaction.dto.ConsumptionDiscountPageQuery;
import com.onecard.transaction.dto.PublishConsumptionDiscountDTO;
import com.onecard.transaction.service.ConsumptionDiscountService;
import com.onecard.transaction.vo.ConsumptionDiscountPageVO;
import com.onecard.transaction.vo.ConsumptionDiscountVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transactions/v1/admin/discounts")
@Tag(name = "消费折扣", description = "一卡通综合管理员配置联机终端消费折扣。")
@SecurityScheme(name = "discountPortalBearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SecurityRequirement(name = "discountPortalBearer")
public class ConsumptionDiscountController {
    private final ConsumptionDiscountService discounts;

    public ConsumptionDiscountController(ConsumptionDiscountService discounts) {
        this.discounts = discounts;
    }

    @GetMapping
    @Operation(summary = "分页查询消费折扣")
    public Result<ConsumptionDiscountPageVO> list(@Valid @ParameterObject @ModelAttribute ConsumptionDiscountPageQuery query) {
        return Result.success(discounts.list(query));
    }

    @PostMapping
    @Operation(summary = "发布消费折扣", description = "结束时间可为空。普通规则按折后金额择优，覆盖规则在同一时段仅可发布一条。")
    public Result<ConsumptionDiscountVO> publish(@Valid @RequestBody PublishConsumptionDiscountDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(discounts.publish(request, authentication.getToken().getSubject()));
    }

    @PostMapping("/{id}/retire")
    @Operation(summary = "停止折扣规则", description = "停用仅影响之后发生的消费。已选定折扣的交易重试继续使用原报价。")
    public Result<Void> retire(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        discounts.retire(id, authentication.getToken().getSubject());
        return Result.success(null);
    }

    @PostMapping("/drafts")
    @Operation(summary = "保存待启用的消费折扣",
            description = "比例与立减金额二选一。门槛按本笔原价或过去 windowDays 的已入账净消费判定。重试复用 operationId。")
    public Result<ConsumptionDiscountVO> saveDraft(@Valid @RequestBody PublishConsumptionDiscountDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(discounts.saveDraft(request, authentication.getToken().getSubject()));
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "启用或停用折扣", description = "已到期的规则不能启用。覆盖规则只能启用一条重叠时段的规则。重试复用 operationId。")
    public Result<ConsumptionDiscountVO> changeStatus(@PathVariable UUID id,
            @Valid @RequestBody ChangeConsumptionDiscountStatusDTO request, JwtAuthenticationToken authentication) {
        return Result.success(discounts.changeStatus(id, request, authentication.getToken().getSubject()));
    }
}
