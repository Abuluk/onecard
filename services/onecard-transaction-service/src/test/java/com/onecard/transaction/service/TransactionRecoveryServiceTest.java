package com.onecard.transaction.service;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionRecoveryServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-19T01:00:00Z");
    private TransactionDebitMapper mapper;
    private TransactionDebitService debitService;
    private TransactionRecoveryService recovery;
    private String operationId;

    @BeforeEach
    void setUp() {
        String databaseUrl = System.getenv("ONECARD_TRANSACTION_RECOVERY_TEST_URL");
        var source = databaseUrl == null
                ? new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")
                : new DriverManagerDataSource(databaseUrl, System.getenv("ONECARD_TRANSACTION_RECOVERY_TEST_USER"),
                        System.getenv("ONECARD_TRANSACTION_RECOVERY_TEST_PASSWORD"));
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(source);
        if (databaseUrl != null) jdbc.update("DELETE FROM transaction_debit");
        mapper = new TransactionDebitMapper(jdbc);
        debitService = mock(TransactionDebitService.class);
        recovery = new TransactionRecoveryService(mapper, debitService, Clock.fixed(NOW, ZoneOffset.UTC));
        operationId = UUID.randomUUID().toString();
        mapper.insert(new DebitFundsDTO(operationId, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "TERMINAL", operationId), NOW);
    }

    @Test
    void unresolvedOperationIsDelayedAndBecomesEligibleAfterRetryTime() {
        recovery.recoverNext();
        recovery.recoverNext();
        verify(debitService, times(1)).advance(operationId);
        var later = new TransactionRecoveryService(mapper, debitService, Clock.fixed(NOW.plusSeconds(6), ZoneOffset.UTC));
        later.recoverNext();
        verify(debitService, times(2)).advance(operationId);
    }

    @Test
    void expiredLeaseCanBeReclaimedWithoutASecondActiveClaim() {
        assertThat(mapper.claimRecovery(operationId, NOW, NOW.plusSeconds(30))).isTrue();
        assertThat(mapper.claimRecovery(operationId, NOW, NOW.plusSeconds(30))).isFalse();
        assertThat(mapper.claimRecovery(operationId, NOW.plusSeconds(31), NOW.plusSeconds(61))).isTrue();
        assertThat(mapper.completeRecovery(operationId, NOW.plusSeconds(30), NOW)).isFalse();
    }

    @Test
    void concurrentWorkersCannotBothClaimTheSameOperation() throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { ready.countDown(); start.await(); return mapper.claimRecovery(operationId, NOW, NOW.plusSeconds(30)); });
            var second = executor.submit(() -> { ready.countDown(); start.await(); return mapper.claimRecovery(operationId, NOW, NOW.plusSeconds(30)); });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(20, TimeUnit.SECONDS) ^ second.get(20, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void failedAttemptIsDelayedAndFailureRemainsVisible() {
        when(debitService.advance(operationId)).thenThrow(new IllegalStateException("downstream failed"));
        assertThatThrownBy(recovery::recoverNext).hasMessageContaining("downstream failed");
        recovery.recoverNext();
        verify(debitService, times(1)).advance(operationId);
    }
}
