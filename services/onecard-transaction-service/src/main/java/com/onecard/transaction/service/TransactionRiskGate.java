package com.onecard.transaction.service;

import com.onecard.common.result.Result;
import com.onecard.risk.api.RiskServiceClient;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecisionVO;
import org.springframework.stereotype.Service;

/** Keeps risk failures fail-closed for transaction orchestration. */
@Service
public class TransactionRiskGate {
    private final RiskServiceClient riskServiceClient;

    public TransactionRiskGate(RiskServiceClient riskServiceClient) {
        this.riskServiceClient = riskServiceClient;
    }

    public Result<RiskDecisionVO> evaluate(EvaluateRiskDTO request) {
        Result<RiskDecisionVO> result = riskServiceClient.evaluate(request);
        if (result == null || !"SUCCESS".equals(result.code())) {
            return Result.failure("RISK_UNAVAILABLE", "Risk service is unavailable; transaction remains unresolved");
        }
        return result;
    }

    public Result<RiskDecisionVO> confirm(String operationId, ConfirmRiskDTO request) {
        Result<RiskDecisionVO> result = riskServiceClient.confirm(operationId, request);
        if (result == null || !"SUCCESS".equals(result.code())) {
            return Result.failure("RISK_UNAVAILABLE", "Risk outcome is unresolved; transaction must not be released");
        }
        return result;
    }
}
