package com.onecard.account.controller;

import com.onecard.account.dto.ReviewHoldDTO;
import com.onecard.account.dto.CompensateHoldDTO;
import com.onecard.account.service.AccountDomainService;
import com.onecard.account.vo.ReviewHoldVO;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "账户待复核处理",
        description = "由授权管理用户处理账户业务产生的待复核预留。接口仅在 onecard.account.review.enabled=true 时启用，每次处置需使用唯一 operationId 并可按原键安全重试。")
@RequestMapping("/api/account/reviews")
@ConditionalOnProperty(name = "onecard.account.review.enabled", havingValue = "true")
public class AccountReviewController {
    private final AccountDomainService account;

    public AccountReviewController(AccountDomainService account) {
        this.account = account;
    }

    @PostMapping
    @Operation(
            summary = "审核待复核账户操作",
            description = "用途：对进入待复核状态的账户预留作审核处理。使用：提交 ReviewHoldDTO，operationId 用于幂等识别，响应返回关联 reservationId 和当前状态。仅对已受理为待复核的操作使用。")
    public Result<ReviewHoldVO> review(@Valid @RequestBody ReviewHoldDTO request, JwtAuthenticationToken authentication) {
        var reservation = account.reviewHold(request, "user:" + authentication.getToken().getSubject());
        return Result.success(new ReviewHoldVO(request.operationId(), reservation.reservationId(), reservation.status().name()));
    }

    @PostMapping("/compensations")
    @Operation(
            summary = "补偿待复核账户操作",
            description = "用途：按业务审批结果对待复核预留执行补偿处置。使用：提交 CompensateHoldDTO，operationId 必须稳定且唯一。该操作只在审核确认需要补偿时调用。")
    public Result<ReviewHoldVO> compensate(@Valid @RequestBody CompensateHoldDTO request, JwtAuthenticationToken authentication) {
        var reservation = account.compensateHold(request, "user:" + authentication.getToken().getSubject());
        return Result.success(new ReviewHoldVO(request.operationId(), reservation.reservationId(), reservation.status().name()));
    }
}
