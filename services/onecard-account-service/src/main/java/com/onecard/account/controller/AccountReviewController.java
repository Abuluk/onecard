package com.onecard.account.controller;

import com.onecard.account.dto.ReviewHoldDTO;
import com.onecard.account.dto.CompensateHoldDTO;
import com.onecard.account.service.AccountDomainService;
import com.onecard.account.vo.ReviewHoldVO;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account/reviews")
@ConditionalOnProperty(name = "onecard.account.review.enabled", havingValue = "true")
public class AccountReviewController {
    private final AccountDomainService account;

    public AccountReviewController(AccountDomainService account) {
        this.account = account;
    }

    @PostMapping
    public Result<ReviewHoldVO> review(@Valid @RequestBody ReviewHoldDTO request, JwtAuthenticationToken authentication) {
        var reservation = account.reviewHold(request, "user:" + authentication.getToken().getSubject());
        return Result.success(new ReviewHoldVO(request.operationId(), reservation.reservationId(), reservation.status().name()));
    }

    @PostMapping("/compensations")
    public Result<ReviewHoldVO> compensate(@Valid @RequestBody CompensateHoldDTO request, JwtAuthenticationToken authentication) {
        var reservation = account.compensateHold(request, "user:" + authentication.getToken().getSubject());
        return Result.success(new ReviewHoldVO(request.operationId(), reservation.reservationId(), reservation.status().name()));
    }
}
