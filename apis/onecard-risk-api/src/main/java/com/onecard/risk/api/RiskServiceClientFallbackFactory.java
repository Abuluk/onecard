package com.onecard.risk.api;

import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecisionVO;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Component
public class RiskServiceClientFallbackFactory implements FallbackFactory<RiskServiceClient> {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(RiskServiceClientFallbackFactory.class);
    @Override
    public RiskServiceClient create(Throwable cause) {
        RuntimeException safeStack = new RuntimeException("Risk service call failed");
        safeStack.setStackTrace(cause.getStackTrace());
        LOG.warn("Risk service fallback exceptionType={}", cause.getClass().getName(), safeStack);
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
