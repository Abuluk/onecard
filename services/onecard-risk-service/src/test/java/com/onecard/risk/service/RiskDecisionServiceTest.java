package com.onecard.risk.service;

import com.onecard.risk.api.dto.ConfirmRiskDTO;
import com.onecard.risk.api.dto.EvaluateRiskDTO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskOutcome;
import com.onecard.risk.api.dto.RiskTransactionMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class RiskDecisionServiceTest {

    @Autowired
    private RiskDecisionService service;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private AccountCardStatusService accountStatusService;

    @BeforeEach
    void resetRiskState() {
        when(accountStatusService.check(any(), any())).thenReturn(AccountCardStatusService.Status.ACTIVE);
        jdbc.update("DELETE FROM risk_audit");
        jdbc.update("DELETE FROM risk_decision");
        jdbc.update("DELETE FROM risk_usage_window");
        jdbc.update("DELETE FROM risk_blacklist");
        jdbc.update("UPDATE risk_rule_head SET version_id = NULL WHERE head_id = 1");
        jdbc.update("DELETE FROM risk_rule_version");
    }

    @Test
    void publishesEvaluatesIdempotentlyAndConfirmsPostedUsage() {
        service.publish(rules("100.00", "100.00", 2), "test-admin");
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        EvaluateRiskDTO request = request("operation-posted", account, card, "20.00", RiskTransactionMode.ONLINE);

        assertThat(service.evaluate(request).decision()).isEqualTo(RiskDecision.PASS);
        assertThat(service.evaluate(request).decision()).isEqualTo(RiskDecision.PASS);
        service.confirm(request.operationId(), new ConfirmRiskDTO(RiskOutcome.POSTED, "account committed"));
        assertThat(service.confirm(request.operationId(), new ConfirmRiskDTO(RiskOutcome.POSTED, "retry")).reason())
                .isEqualTo("POSTED");
        assertThatThrownBy(() -> service.confirm(request.operationId(), new ConfirmRiskDTO(RiskOutcome.FAILED, "conflict")))
                .hasMessageContaining("conflict");
        assertThat(jdbc.queryForObject("SELECT posted_count FROM risk_usage_window WHERE subject_type = 'ACCOUNT' "
                + "AND subject_id = ?", Long.class, account.toString())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT reserved_count FROM risk_usage_window WHERE subject_type = 'ACCOUNT' "
                + "AND subject_id = ?", Long.class, account.toString())).isEqualTo(0L);
    }

    @Test
    void rejectsLimitAndReleasesUsageWhenDownstreamFails() {
        service.publish(rules("10.00", "10.00", 1), "test-admin");
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        EvaluateRiskDTO first = request("operation-failed", account, card, "10.00", RiskTransactionMode.ONLINE);
        assertThat(service.evaluate(first).decision()).isEqualTo(RiskDecision.PASS);
        service.confirm(first.operationId(), new ConfirmRiskDTO(RiskOutcome.FAILED, "account rejected"));
        assertThat(service.evaluate(request("operation-next", account, card, "10.00", RiskTransactionMode.ONLINE)).decision())
                .isEqualTo(RiskDecision.PASS);
    }

    @Test
    void offlineRiskRejectionNeedsReviewAndIdempotencyConflictIsRejected() {
        service.publish(rules("5.00", "5.00", 1), "test-admin");
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        EvaluateRiskDTO request = request("operation-offline", account, card, "6.00", RiskTransactionMode.OFFLINE_REPLAY);
        assertThat(service.evaluate(request).decision()).isEqualTo(RiskDecision.NEED_REVIEW);
        assertThatThrownBy(() -> service.confirm(request.operationId(), new ConfirmRiskDTO(RiskOutcome.POSTED, "review approved")))
                .hasMessageContaining("review");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_usage_window WHERE subject_type = 'ACCOUNT' "
                + "AND subject_id = ? AND posted_count > 0", Long.class, account.toString())).isZero();
        assertThatThrownBy(() -> service.evaluate(new EvaluateRiskDTO(request.operationId(), account, card,
                "4.00", RiskTransactionMode.OFFLINE_REPLAY, request.occurredAt())))
                .hasMessageContaining("Operation content differs")
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .satisfies(error -> assertThat(((org.springframework.web.server.ResponseStatusException) error)
                        .getStatusCode().value()).isEqualTo(409));
    }

    @Test
    void blacklistRejectsOnlineAndUnavailableRulesFailClosed() {
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        jdbc.update("INSERT INTO risk_blacklist (entry_id, subject_type, subject_id, active_from, actor_id, reason) "
                + "VALUES (?, 'CARD', ?, ?, 'test-admin', 'test')", UUID.randomUUID().toString(), card.toString(), Instant.parse("2026-11-19T01:00:00Z"));
        service.publish(rules("100.00", "100.00", 5), "test-admin");
        assertThat(service.evaluate(request("operation-blacklisted", account, card, "1.00", RiskTransactionMode.ONLINE)).decision())
                .isEqualTo(RiskDecision.REJECT);
        jdbc.update("UPDATE risk_rule_head SET version_id = NULL WHERE head_id = 1");
        assertThat(service.evaluate(request("operation-no-rules", UUID.randomUUID(), UUID.randomUUID(), "1.00",
                RiskTransactionMode.ONLINE)).decision()).isEqualTo(RiskDecision.UNAVAILABLE);
        assertThat(service.evaluate(request("offline-no-rules", UUID.randomUUID(), UUID.randomUUID(), "1.00",
                RiskTransactionMode.OFFLINE_REPLAY)).decision()).isEqualTo(RiskDecision.NEED_REVIEW);
    }

    @Test
    void accountStatusFailureCannotReserveOrPass() {
        service.publish(rules("100.00", "100.00", 5), "test-admin");
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        when(accountStatusService.check(account, card)).thenReturn(AccountCardStatusService.Status.REJECTED);
        assertThat(service.evaluate(request("account-rejected", account, card, "1.00", RiskTransactionMode.ONLINE)).decision())
                .isEqualTo(RiskDecision.REJECT);
        when(accountStatusService.check(account, card)).thenReturn(AccountCardStatusService.Status.UNAVAILABLE);
        assertThat(service.evaluate(request("account-unavailable", account, card, "1.00", RiskTransactionMode.ONLINE)).decision())
                .isEqualTo(RiskDecision.UNAVAILABLE);
        assertThat(service.evaluate(request("offline-unavailable", account, card, "1.00", RiskTransactionMode.OFFLINE_REPLAY)).decision())
                .isEqualTo(RiskDecision.NEED_REVIEW);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_usage_window", Long.class)).isZero();
    }

    @Test
    void sameKeyRecoversAfterAccountOrRulesBecomeAvailable() {
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        EvaluateRiskDTO accountRequest = request("retry-account", account, card, "1.00", RiskTransactionMode.ONLINE);
        service.publish(rules("100.00", "100.00", 5), "test-admin");
        when(accountStatusService.check(account, card)).thenReturn(AccountCardStatusService.Status.UNAVAILABLE,
                AccountCardStatusService.Status.ACTIVE);
        assertThat(service.evaluate(accountRequest).decision()).isEqualTo(RiskDecision.UNAVAILABLE);
        assertThat(service.evaluate(accountRequest).decision()).isEqualTo(RiskDecision.PASS);
        assertThatThrownBy(() -> service.evaluate(new EvaluateRiskDTO(accountRequest.operationId(), account, card,
                "2.00", RiskTransactionMode.ONLINE, accountRequest.occurredAt()))).hasMessageContaining("differs");

        jdbc.update("UPDATE risk_rule_head SET version_id = NULL WHERE head_id = 1");
        EvaluateRiskDTO ruleRequest = request("retry-rules", UUID.randomUUID(), UUID.randomUUID(), "1.00", RiskTransactionMode.ONLINE);
        assertThat(service.evaluate(ruleRequest).decision()).isEqualTo(RiskDecision.UNAVAILABLE);
        service.publish(rules("100.00", "100.00", 5), "test-admin");
        assertThat(service.evaluate(ruleRequest).decision()).isEqualTo(RiskDecision.PASS);
    }

    @Test
    void concurrentRetriesAfterUnavailableReserveOnlyOnce() throws Exception {
        service.publish(rules("100.00", "100.00", 5), "test-admin");
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        EvaluateRiskDTO request = request("retry-concurrent", account, card, "1.00", RiskTransactionMode.ONLINE);
        when(accountStatusService.check(account, card)).thenReturn(AccountCardStatusService.Status.UNAVAILABLE);
        assertThat(service.evaluate(request).decision()).isEqualTo(RiskDecision.UNAVAILABLE);
        when(accountStatusService.check(account, card)).thenReturn(AccountCardStatusService.Status.ACTIVE);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<RiskDecision> first = executor.submit(() -> evaluateAfter(start, request));
            Future<RiskDecision> second = executor.submit(() -> evaluateAfter(start, request));
            start.countDown();
            assertThat(first.get()).isEqualTo(RiskDecision.PASS);
            assertThat(second.get()).isEqualTo(RiskDecision.PASS);
            assertThat(jdbc.queryForObject("SELECT reserved_count FROM risk_usage_window WHERE subject_type = 'ACCOUNT' "
                    + "AND subject_id = ?", Long.class, account.toString())).isEqualTo(1L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void offlineReplayRequiresReviewEvenWhenRulesPassWithoutVerifiedDeviceEvidence() {
        service.publish(rules("100.00", "100.00", 5), "test-admin");
        var decision = service.evaluate(request("offline-no-proof", UUID.randomUUID(), UUID.randomUUID(),
                "1.00", RiskTransactionMode.OFFLINE_REPLAY));
        assertThat(decision.decision()).isEqualTo(RiskDecision.NEED_REVIEW);
        assertThat(decision.reason()).isEqualTo("DEVICE_EVIDENCE_UNVERIFIED");
        assertThat(decision.usageReserved()).isFalse();
    }

    @Test
    void serializesConcurrentUsageForTheSameAccountAndCard() throws Exception {
        service.publish(rules("10.00", "10.00", 1), "test-admin");
        UUID account = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<RiskDecision> first = executor.submit(() -> evaluateAfter(start,
                    request("operation-concurrent-a", account, card, "1.00", RiskTransactionMode.ONLINE)));
            Future<RiskDecision> second = executor.submit(() -> evaluateAfter(start,
                    request("operation-concurrent-b", account, card, "1.00", RiskTransactionMode.ONLINE)));
            start.countDown();
            int passes = (first.get() == RiskDecision.PASS ? 1 : 0) + (second.get() == RiskDecision.PASS ? 1 : 0);
            assertThat(passes).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentIdenticalOperationReturnsTheSameDecisionOnce() throws Exception {
        service.publish(rules("10.00", "10.00", 1), "test-admin");
        EvaluateRiskDTO request = request("operation-concurrent-same", UUID.randomUUID(), UUID.randomUUID(),
                "1.00", RiskTransactionMode.ONLINE);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<RiskDecision> first = executor.submit(() -> evaluateAfter(start, request));
            Future<RiskDecision> second = executor.submit(() -> evaluateAfter(start, request));
            start.countDown();
            assertThat(first.get()).isEqualTo(RiskDecision.PASS);
            assertThat(second.get()).isEqualTo(RiskDecision.PASS);
            assertThat(jdbc.queryForObject("SELECT reserved_count FROM risk_usage_window WHERE subject_type = 'ACCOUNT' "
                    + "AND subject_id = ?", Long.class, request.accountId().toString())).isEqualTo(1L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentPublishAndRollbackCreateDistinctVersions() throws Exception {
        long initial = service.publish(rules("10.00", "10.00", 1), "test-admin").versionId();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Long> published = executor.submit(() -> {
                start.await();
                return service.publish(rules("20.00", "20.00", 2), "test-admin").versionId();
            });
            Future<Long> rolledBack = executor.submit(() -> {
                start.await();
                return service.rollback(initial, "restore", "test-admin").versionId();
            });
            start.countDown();
            assertThat(published.get()).isNotEqualTo(rolledBack.get());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_rule_version", Long.class)).isEqualTo(3L);
        } finally {
            executor.shutdownNow();
        }
    }

    private RiskDecision evaluateAfter(CountDownLatch start, EvaluateRiskDTO request) throws InterruptedException {
        start.await();
        return service.evaluate(request).decision();
    }

    private PublishRiskRulesDTO rules(String single, String daily, long count) {
        return new PublishRiskRulesDTO(new BigDecimal(single), new BigDecimal(daily), count,
                new BigDecimal(single), new BigDecimal(daily), count, "test rule");
    }

    private EvaluateRiskDTO request(String operation, UUID account, UUID card, String amount, RiskTransactionMode mode) {
        return new EvaluateRiskDTO(operation, account, card, amount, mode, Instant.parse("2026-11-19T02:00:00Z"));
    }
}
