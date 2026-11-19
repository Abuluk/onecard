package com.onecard.transaction.service;

import com.onecard.common.result.Result;
import com.onecard.risk.api.RiskServiceClient;
import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.risk.api.dto.RiskOutcome;
import com.onecard.risk.api.dto.RiskTransactionMode;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransactionRiskGateTest {
    private final RiskServiceClient client = mock(RiskServiceClient.class);
    private final TransactionRiskGate gate = new TransactionRiskGate(client);
    private final EvaluateRiskDTO request = new EvaluateRiskDTO("op-1", UUID.randomUUID(), UUID.randomUUID(), "1.00",
            RiskTransactionMode.ONLINE, Instant.parse("2026-11-19T02:00:00Z"));

    @Test
    void passesDurableRiskDecisionToTransactionFlow() {
        RiskDecisionVO decision = new RiskDecisionVO("op-1", RiskDecision.PASS, "PASS", 1,
                request.occurredAt(), true);
        when(client.evaluate(request)).thenReturn(Result.success(decision));
        assertThat(gate.evaluate(request).data()).isEqualTo(decision);
    }

    @Test
    void failClosedWhenRiskClientReturnsFailure() {
        when(client.evaluate(request)).thenReturn(Result.failure("RISK_UNAVAILABLE", "downstream"));
        assertThat(gate.evaluate(request).code()).isEqualTo("RISK_UNAVAILABLE");
        when(client.confirm("op-1", new ConfirmRiskDTO(RiskOutcome.UNKNOWN, "timeout")))
                .thenReturn(Result.failure("RISK_UNAVAILABLE", "downstream"));
        assertThat(gate.confirm("op-1", new ConfirmRiskDTO(RiskOutcome.UNKNOWN, "timeout")).code())
                .isEqualTo("RISK_UNAVAILABLE");
    }
}
