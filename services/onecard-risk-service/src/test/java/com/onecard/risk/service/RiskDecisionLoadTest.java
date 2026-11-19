package com.onecard.risk.service;

import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskTransactionMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
@EnabledIfEnvironmentVariable(named = "ONECARD_RISK_LOAD_ENABLED", matches = "true")
class RiskDecisionLoadTest {
    private static final int SAMPLE_COUNT = Integer.parseInt(System.getenv().getOrDefault("ONECARD_RISK_LOAD_SAMPLES", "540"));
    private static final int DURATION_SECONDS = Integer.parseInt(System.getenv().getOrDefault("ONECARD_RISK_LOAD_SECONDS", "10"));
    @Autowired private RiskDecisionService service;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private AccountCardStatusService accountStatus;

    @Test
    void recordsShortBusinessRuleAndDatabaseLoadBaseline() throws Exception {
        when(accountStatus.check(any(), any())).thenReturn(AccountCardStatusService.Status.ACTIVE);
        service.publish(new PublishRiskRulesDTO(new BigDecimal("100.00"), new BigDecimal("10000.00"), 1000L,
                new BigDecimal("100.00"), new BigDecimal("10000.00"), 1000L, "short load baseline"), "load-test");
        String run = UUID.randomUUID().toString();
        long[] latencies = new long[SAMPLE_COUNT];
        long[] queueDelays = new long[SAMPLE_COUNT];
        AtomicInteger completed = new AtomicInteger();
        long started = System.nanoTime();
        try (var executor = Executors.newScheduledThreadPool(64)) {
            List<Future<RiskDecision>> futures = new ArrayList<>(SAMPLE_COUNT);
            for (int index = 0; index < SAMPLE_COUNT; index++) {
                final int sample = index;
                final long scheduledNanos = index * 1_000_000_000L * DURATION_SECONDS / SAMPLE_COUNT;
                futures.add(executor.schedule(() -> {
                    long start = System.nanoTime();
                    queueDelays[sample] = Math.max(0, start - started - scheduledNanos);
                    var request = new EvaluateRiskDTO(run + ":" + sample, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                            RiskTransactionMode.ONLINE, Instant.parse("2026-11-19T02:00:00Z"));
                    RiskDecision result = service.evaluate(request).decision();
                    latencies[sample] = System.nanoTime() - start;
                    int count = completed.incrementAndGet();
                    if (count % 10000 == 0) System.out.printf("risk-db-load-progress completed=%d total=%d%n", count, SAMPLE_COUNT);
                    return result;
                }, scheduledNanos, TimeUnit.NANOSECONDS));
            }
            for (Future<RiskDecision> future : futures) assertThat(future.get(120, TimeUnit.SECONDS)).isEqualTo(RiskDecision.PASS);
        }
        long elapsed = System.nanoTime() - started;
        Arrays.sort(latencies);
        Arrays.sort(queueDelays);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_decision WHERE operation_id LIKE ?",
                Long.class, run + ":%")).isEqualTo((long) SAMPLE_COUNT);
        System.out.printf("risk-db-load samples=%d offered_per_second=%.2f elapsed_seconds=%.2f completed_per_second=%.2f "
                        + "p50_ms=%.2f p95_ms=%.2f p99_ms=%.2f queue_p95_ms=%.2f queue_max_ms=%.2f%n",
                SAMPLE_COUNT, (double) SAMPLE_COUNT / DURATION_SECONDS, elapsed / 1_000_000_000.0,
                SAMPLE_COUNT * 1_000_000_000.0 / elapsed, latencies[SAMPLE_COUNT / 2 - 1] / 1_000_000.0,
                latencies[SAMPLE_COUNT * 95 / 100 - 1] / 1_000_000.0, latencies[SAMPLE_COUNT * 99 / 100 - 1] / 1_000_000.0,
                queueDelays[SAMPLE_COUNT * 95 / 100 - 1] / 1_000_000.0, queueDelays[SAMPLE_COUNT - 1] / 1_000_000.0);
    }
}
