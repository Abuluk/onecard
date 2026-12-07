package com.onecard.transaction.service;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.entity.TransactionDebit.State;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.ArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
    private JdbcTemplate jdbc;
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
        jdbc = new JdbcTemplate(source);
        if (databaseUrl != null) jdbc.update("DELETE FROM transaction_debit");
        mapper = new TransactionDebitMapper(jdbc);
        debitService = mock(TransactionDebitService.class);
        recovery = new TransactionRecoveryService(mapper, debitService, Clock.fixed(NOW, ZoneOffset.UTC));
        operationId = UUID.randomUUID().toString();
        mapper.insert(new DebitFundsDTO(operationId, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "TERMINAL", operationId), NOW.minusSeconds(30));
    }

    @Test
    void unresolvedOperationIsDelayedAndBecomesEligibleAfterRetryTime() {
        when(debitService.get(operationId)).thenReturn(transaction(State.RISK_PENDING));
        recovery.recoverNext();
        recovery.recoverNext();
        verify(debitService, times(1)).advance(operationId);
        var later = new TransactionRecoveryService(mapper, debitService, Clock.fixed(NOW.plusSeconds(6), ZoneOffset.UTC));
        later.recoverNext();
        verify(debitService, times(2)).advance(operationId);
    }

    @Test
    void oneLeaseAdvancesThroughConsecutiveStatesWithoutWaitingForTheNextPoll() {
        when(debitService.get(operationId)).thenReturn(transaction(State.RISK_PENDING));
        when(debitService.advance(operationId)).thenReturn(transaction(State.DEBIT_PENDING),
                transaction(State.POSTED_PENDING_CONFIRMATION), transaction(State.COMPLETED));

        recovery.recoverNext();

        verify(debitService, times(3)).advance(operationId);
    }

    @Test
    void onePollSubmitsMultipleEligibleOperations() {
        var tasks = new ArrayList<Runnable>();
        var asynchronous = new TransactionRecoveryService(mapper, debitService,
                Clock.fixed(NOW, ZoneOffset.UTC), tasks::add);
        String second = UUID.randomUUID().toString();
        mapper.insert(new DebitFundsDTO(second, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "TERMINAL", second), NOW.minusSeconds(30));
        when(debitService.get(operationId)).thenReturn(transaction(State.RISK_PENDING));
        when(debitService.get(second)).thenReturn(transaction(second, State.RISK_PENDING));

        asynchronous.recoverNext();

        assertThat(tasks).hasSize(2);
    }

    @Test
    void recoveryBatchPrioritizesTheEarliestDueLease() {
        jdbc.update("UPDATE transaction_debit SET update_time = ?, recovery_after = ? WHERE operation_id = ?",
                Timestamp.from(NOW), Timestamp.from(NOW.minusSeconds(10)), operationId);
        String laterRetry = UUID.randomUUID().toString();
        mapper.insert(new DebitFundsDTO(laterRetry, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "TERMINAL", laterRetry), NOW.minusSeconds(30));

        assertThat(mapper.nextRecovery(NOW)).isEqualTo(operationId);
    }

    @Test
    void anUnchangedStateEndsTheCurrentRecoveryAttempt() {
        when(debitService.get(operationId)).thenReturn(transaction(State.POSTED_PENDING_CONFIRMATION));
        when(debitService.advance(operationId)).thenReturn(transaction(State.POSTED_PENDING_CONFIRMATION));

        recovery.recoverNext();

        verify(debitService).advance(operationId);
    }

    @Test
    void aTerminalStateIsNotAdvancedAgain() {
        when(debitService.get(operationId)).thenReturn(transaction(State.COMPLETED));

        recovery.recoverNext();

        verify(debitService, org.mockito.Mockito.never()).advance(operationId);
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
        var observedMapper = org.mockito.Mockito.spy(mapper);
        var singleWorker = new TransactionRecoveryService(observedMapper, debitService,
                Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run, 1);
        when(debitService.get(operationId)).thenReturn(transaction(State.RISK_PENDING));
        when(debitService.advance(operationId)).thenThrow(new IllegalStateException("downstream failed"))
                .thenReturn(transaction(State.RISK_PENDING));
        assertThatThrownBy(singleWorker::recoverNext).hasMessageContaining("downstream failed");
        singleWorker.recoverNext();
        verify(observedMapper, times(2)).nextRecoveryBatch(NOW, 1);
        verify(debitService, times(1)).advance(operationId);

        var later = new TransactionRecoveryService(observedMapper, debitService,
                Clock.fixed(NOW.plusSeconds(6), ZoneOffset.UTC), Runnable::run, 1);
        later.recoverNext();
        verify(debitService, times(2)).advance(operationId);
    }

    @Test
    void dispatchKeepsLeaseUntilWorkerFinishesAndDoesNotBlockScheduler() {
        var tasks = new ArrayList<Runnable>();
        var asynchronous = new TransactionRecoveryService(mapper, debitService,
                Clock.fixed(NOW, ZoneOffset.UTC), tasks::add);
        when(debitService.get(operationId)).thenReturn(transaction(State.RISK_PENDING));
        asynchronous.recoverNext();
        asynchronous.recoverNext();
        assertThat(tasks).hasSize(1);
        assertThat(mapper.claimRecovery(operationId, NOW, NOW.plusSeconds(30))).isFalse();
        tasks.getFirst().run();
        verify(debitService).advance(operationId);
        assertThat(mapper.claimRecovery(operationId, NOW.plusSeconds(6), NOW.plusSeconds(36))).isTrue();
    }

    @Test
    void fullWorkerPoolDoesNotClaimMoreOperationsUntilAWorkerFinishes() {
        var tasks = new ArrayList<Runnable>();
        var limited = new TransactionRecoveryService(mapper, debitService,
                Clock.fixed(NOW, ZoneOffset.UTC), tasks::add, 1);
        String second = UUID.randomUUID().toString();
        mapper.insert(new DebitFundsDTO(second, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "TERMINAL", second), NOW.minusSeconds(30));
        when(debitService.get(operationId)).thenReturn(transaction(State.RISK_PENDING));
        when(debitService.get(second)).thenReturn(transaction(second, State.RISK_PENDING));

        limited.recoverNext();
        limited.recoverNext();

        assertThat(tasks).hasSize(1);
        assertThat(mapper.nextRecovery(NOW)).isNotNull();

        tasks.getFirst().run();
        limited.recoverNext();

        assertThat(tasks).hasSize(2);
    }

    @Test
    void concurrentPollDoesNotScanWhileTheCurrentPollIsClaimingWork() throws Exception {
        var observedMapper = mock(TransactionDebitMapper.class);
        var tasks = new ArrayList<Runnable>();
        var queryStarted = new CountDownLatch(1);
        var releaseQuery = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        var secondFinished = new CountDownLatch(1);
        var queryCount = new AtomicInteger();
        when(observedMapper.nextRecoveryBatch(NOW, 1)).thenAnswer(invocation -> {
            if (queryCount.incrementAndGet() == 1) {
                queryStarted.countDown();
                assertThat(releaseQuery.await(5, TimeUnit.SECONDS)).isTrue();
            }
            return java.util.List.of(operationId);
        });
        when(observedMapper.claimRecovery(operationId, NOW, NOW.plusSeconds(30))).thenReturn(true);
        var concurrent = new TransactionRecoveryService(observedMapper, debitService,
                Clock.fixed(NOW, ZoneOffset.UTC), tasks::add, 1);

        try (var callers = Executors.newFixedThreadPool(2)) {
            var first = callers.submit(concurrent::recoverNext);
            assertThat(queryStarted.await(5, TimeUnit.SECONDS)).isTrue();
            var second = callers.submit(() -> {
                secondStarted.countDown();
                concurrent.recoverNext();
                secondFinished.countDown();
            });
            assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(secondFinished.await(100, TimeUnit.MILLISECONDS)).isFalse();
            releaseQuery.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
        } finally {
            releaseQuery.countDown();
        }

        assertThat(queryCount.get()).isEqualTo(1);
        assertThat(tasks).hasSize(1);
    }

    @Test
    void saturatedWorkerReleasesLeaseForRetry() {
        var observedMapper = org.mockito.Mockito.spy(mapper);
        var saturated = new TransactionRecoveryService(observedMapper, debitService,
                Clock.fixed(NOW, ZoneOffset.UTC), task -> { throw new RejectedExecutionException("full"); }, 1);
        assertThatThrownBy(saturated::recoverNext).isInstanceOf(RejectedExecutionException.class);
        saturated.recoverNext();
        verify(observedMapper, times(2)).nextRecoveryBatch(NOW, 1);
        assertThat(mapper.claimRecovery(operationId, NOW.plusSeconds(6), NOW.plusSeconds(36))).isTrue();
    }

    @Test
    void aNewSubmissionGetsAHeadStartBeforeRecoveryCanClaimIt() {
        assertThat(mapper.claimRecovery(operationId, NOW, NOW.plusSeconds(60))).isTrue();
        String fresh = UUID.randomUUID().toString();
        mapper.insert(new DebitFundsDTO(fresh, UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "TERMINAL", fresh), NOW);
        assertThat(mapper.nextRecovery(NOW)).isNull();
        assertThat(mapper.claimRecovery(fresh, NOW, NOW.plusSeconds(30))).isFalse();
        assertThat(mapper.claimRecovery(fresh, NOW.plusSeconds(29), NOW.plusSeconds(59))).isFalse();
        assertThat(mapper.nextRecovery(NOW.plusSeconds(30))).isEqualTo(fresh);
        assertThat(mapper.claimRecovery(fresh, NOW.plusSeconds(30), NOW.plusSeconds(60))).isTrue();
    }

    private TransactionDebit transaction(State state) {
        return transaction(operationId, state);
    }

    private TransactionDebit transaction(String id, State state) {
        TransactionDebit stored = mapper.find(id);
        return new TransactionDebit(stored.operationId(), stored.accountId(), stored.cardId(), stored.amount(),
                stored.currency(), stored.sourceType(), stored.sourceRef(), stored.occurredAt(), state,
                stored.journalId(), stored.riskReason(), stored.accountProtocol(), stored.accountReason());
    }
}
