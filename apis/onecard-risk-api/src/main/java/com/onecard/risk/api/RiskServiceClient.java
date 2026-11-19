package com.onecard.risk.api;

import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecisionVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "onecard-risk-service", path = "/api/risk/internal/v1", fallbackFactory = RiskServiceClientFallbackFactory.class)
public interface RiskServiceClient {
    @PostMapping("/decisions")
    Result<RiskDecisionVO> evaluate(@RequestBody EvaluateRiskDTO request);

    @PostMapping("/decisions/{operationId}/outcome")
    Result<RiskDecisionVO> confirm(@PathVariable String operationId, @RequestBody ConfirmRiskDTO request);
}
