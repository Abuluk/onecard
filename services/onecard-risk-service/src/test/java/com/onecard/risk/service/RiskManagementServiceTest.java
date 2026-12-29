package com.onecard.risk.service;

import com.onecard.risk.api.dto.AddBlacklistDTO;
import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import com.onecard.risk.api.dto.BlacklistSubjectType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class RiskManagementServiceTest {
    @Autowired private RiskManagementService service;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private AccountCardStatusService accountStatus;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM risk_management_command");
        jdbc.update("DELETE FROM risk_audit");
        jdbc.update("DELETE FROM risk_decision");
        jdbc.update("DELETE FROM risk_blacklist");
        jdbc.update("UPDATE risk_rule_head SET version_id = NULL WHERE head_id = 1");
        jdbc.update("DELETE FROM risk_rule_version");
    }

    @Test
    void repeatedPublishAndRollbackReturnTheirOriginalVersions() {
        var request = rules("10.00");
        var published = service.publish("publish-1", request, "admin");
        assertThat(service.publish("publish-1", request, "admin")).isEqualTo(published);
        assertThatThrownBy(() -> service.publish("publish-1", rules("11.00"), "admin"))
                .hasMessageContaining("conflict");
        var rollback = service.rollback("rollback-1", published.versionId(), "restore", "admin");
        assertThat(service.rollback("rollback-1", published.versionId(), "restore", "admin")).isEqualTo(rollback);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_rule_version", Integer.class)).isEqualTo(2);
    }

    @Test
    void savesInactiveRulesAndActivatesTheSelectedVersionWithoutCopyingIt() {
        var original = service.publish("initial", rules("10.00"), "admin");
        var draft = service.saveDraft("draft", rules("20.00"), "admin");
        assertThat(draft.active()).isFalse();
        assertThat(service.saveDraft("draft", rules("20.00"), "admin")).isEqualTo(draft);
        assertThat(activeVersion()).isEqualTo(original.versionId());

        assertThat(service.activate("activate", draft.versionId(), "use selected rule", "admin").active()).isTrue();
        assertThat(activeVersion()).isEqualTo(draft.versionId());
        service.activate("restore-original", original.versionId(), "restore previous selection", "admin");
        service.activate("activate", draft.versionId(), "use selected rule", "admin");
        assertThat(activeVersion()).isEqualTo(original.versionId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_rule_version", Integer.class)).isEqualTo(2);
        assertThatThrownBy(() -> service.activate("missing", 999L, "missing version", "admin"))
                .hasMessageContaining("not found");
    }

    private long activeVersion() {
        return jdbc.queryForObject("SELECT version_id FROM risk_rule_head WHERE head_id = 1", Long.class);
    }

    @Test
    void blacklistWritesAreIdempotentAndBoundToActor() {
        var request = new AddBlacklistDTO(BlacklistSubjectType.CARD, UUID.randomUUID(),
                Instant.parse("2026-11-19T00:00:00Z"), null, "lost card");
        var entry = service.addBlacklist("blacklist-1", request, "admin");
        assertThat(service.addBlacklist("blacklist-1", request, "admin")).isEqualTo(entry);
        assertThatThrownBy(() -> service.addBlacklist("blacklist-1", request, "other-admin"))
                .hasMessageContaining("conflict");
        service.revokeBlacklist("revoke-1", entry.entryId(), "resolved", "admin");
        service.revokeBlacklist("revoke-1", entry.entryId(), "resolved", "admin");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_blacklist", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_audit WHERE action = 'BLACKLIST_REVOKED'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void concurrentIdenticalPublishCreatesOneVersion() throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { ready.countDown(); start.await(); return service.publish("race-1", rules("10.00"), "admin"); });
            var second = executor.submit(() -> { ready.countDown(); start.await(); return service.publish("race-1", rules("10.00"), "admin"); });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(second.get(20, TimeUnit.SECONDS));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_rule_version", Integer.class)).isEqualTo(1);
    }

    @Test
    void failedManagementCommandRollsBackItsIdentityAndCanBeRetried() {
        assertThatThrownBy(() -> service.rollback("retryable-command", 999L, "restore", "admin"))
                .hasMessageContaining("not found");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM risk_management_command WHERE operation_id = ?",
                Integer.class, "retryable-command")).isZero();
        assertThat(service.publish("retryable-command", rules("10.00"), "admin").versionId()).isPositive();
    }

    private static PublishRiskRulesDTO rules(String single) {
        return new PublishRiskRulesDTO(new BigDecimal(single), new BigDecimal("100.00"), 10L,
                new BigDecimal(single), new BigDecimal("100.00"), 10L, "test publication");
    }
}
