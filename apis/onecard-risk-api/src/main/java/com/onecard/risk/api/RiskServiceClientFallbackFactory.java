package com.onecard.risk.api;

import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecisionVO;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class RiskServiceClientFallbackFactory implements FallbackFactory<RiskServiceClient> {
    @Override
    public RiskServiceClient create(Throwable cause) {
        return new RiskServiceClient() {
            @Override
            public Result<RiskDecisionVO> evaluate(EvaluateRiskDTO request) {
                return Result.failure("RISK_UNAVAILABLE", "Risk service is unavailable; transaction must not be released");
            }

            @Override
            public Result<RiskDecisionVO> confirm(String operationId, ConfirmRiskDTO request) {
                return Result.failure("RISK_UNAVAILABLE", "Risk service is unavailable; outcome remains unresolved");
            }
        };
    }
}
