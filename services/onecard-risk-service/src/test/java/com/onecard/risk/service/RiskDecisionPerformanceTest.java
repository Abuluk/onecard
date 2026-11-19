package com.onecard.risk.service;

import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskTransactionMode;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class RiskDecisionPerformanceTest {
    @Autowired
    private RiskDecisionService service;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoBean
    private AccountCardStatusService accountStatusService;

    @BeforeEach
    void reset() {
        when(accountStatusService.check(any(), any())).thenReturn(AccountCardStatusService.Status.ACTIVE);
        jdbc.update("DELETE FROM risk_audit");
        jdbc.update("DELETE FROM risk_decision");
        jdbc.update("DELETE FROM risk_usage_window");
        jdbc.update("DELETE FROM risk_blacklist");
        jdbc.update("UPDATE risk_rule_head SET version_id = NULL WHERE head_id = 1");
        jdbc.update("DELETE FROM risk_rule_version");
        service.publish(new PublishRiskRulesDTO(new BigDecimal("100.00"), new BigDecimal("10000.00"), 1000L,
                new BigDecimal("100.00"), new BigDecimal("10000.00"), 1000L, "performance baseline"), "test-admin");
    }

    @Test
    void recordsASequentialDevelopmentLatencyBaseline() {
        for (int i = 0; i < 10; i++) {
            service.evaluate(request("warmup-" + i));
        }
        long[] nanos = new long[100];
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            assertThat(service.evaluate(request("sample-" + i)).decision()).isEqualTo(RiskDecision.PASS);
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        long p50 = nanos[49];
        long p95 = nanos[94];
        long p99 = nanos[98];
        System.out.printf("risk-development-baseline samples=%d p50_ms=%.3f p95_ms=%.3f p99_ms=%.3f%n",
                nanos.length, millis(p50), millis(p95), millis(p99));
        assertThat(Duration.ofNanos(p95)).isLessThan(Duration.ofSeconds(1));
    }

    private EvaluateRiskDTO request(String operationId) {
        return new EvaluateRiskDTO(operationId, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                RiskTransactionMode.ONLINE, Instant.parse("2026-11-19T02:00:00Z"));
    }

    private double millis(long nanos) {
        return nanos / 1_000_000.0;
    }
}
