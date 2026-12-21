package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.DebitCommandStatus;
import com.onecard.account.api.dto.DebitCommandVO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.transaction.entity.TransactionDebit;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionDebitServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-19T01:00:00Z");
    private TransactionRiskGate risk;
    private AccountServiceClient account;
    private TransactionDebitService service;
    private JdbcTemplate jdbc;
    private DebitFundsDTO debit;

    @BeforeEach
    void setUp() {
        String databaseUrl = System.getenv("ONECARD_TRANSACTION_TEST_URL");
        var source = databaseUrl == null
                ? new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")
                : new DriverManagerDataSource(databaseUrl, System.getenv("ONECARD_TRANSACTION_TEST_USER"),
                        System.getenv("ONECARD_TRANSACTION_TEST_PASSWORD"));
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        risk = mock(TransactionRiskGate.class);
        account = mock(AccountServiceClient.class);
        jdbc = new JdbcTemplate(source);
        service = new TransactionDebitService(new TransactionDebitMapper(jdbc), risk, account,
                Clock.fixed(NOW, ZoneOffset.UTC));
        String operationId = UUID.randomUUID().toString();
        debit = new DebitFundsDTO(operationId, UUID.randomUUID(), UUID.randomUUID(), "10.00",
                CurrencyCode.CNY, "TERMINAL", operationId);
    }

    @Test
    void submitCompletesOnlyAfterAccountAndRiskConfirmAndQueryIsReadOnly() {
        var committed = posted();
        when(risk.evaluate(any())).thenReturn(Result.success(decision(RiskDecision.PASS)));
        when(account.submitDebitCommand(debit)).thenReturn(Result.success(committed));
        when(risk.confirm(eq(debit.operationId()), any())).thenReturn(Result.success(
                new RiskDecisionVO(debit.operationId(), RiskDecision.PASS, "POSTED", 1, NOW, false)));
        assertThat(service.submit(debit).state()).isEqualTo(TransactionDebit.State.COMPLETED);
        assertThat(service.get(debit.operationId()).journalId()).isEqualTo(committed.journalId());
        assertThat(service.submit(debit).state()).isEqualTo(TransactionDebit.State.COMPLETED);
        verify(account).submitDebitCommand(debit);
        assertThatThrownBy(() -> service.get("missing")).hasMessageContaining("not found");
    }

    @Test
    void persistsIdentityBeforeCallingDownstreamAndRejectsChangedContent() {
        TransactionDebit first = service.register(debit);
        assertThat(first.state()).isEqualTo(TransactionDebit.State.RISK_PENDING);
        assertThat(first.occurredAt()).isEqualTo(NOW);
        assertThat(service.register(debit)).isEqualTo(first);
        var changed = new DebitFundsDTO(debit.operationId(), debit.accountId(), debit.cardId(), "11.00",
                debit.currency(), debit.sourceType(), debit.sourceRef());
        assertThatThrownBy(() -> service.register(changed)).hasMessageContaining("conflict");
        verify(risk, never()).evaluate(any());
        verify(account, never()).submitDebitCommand(any());
    }

    @Test
    void persistsReservationAuthorizationForAccountCommandRecovery() {
        UUID reservationId = UUID.randomUUID();
        DebitFundsDTO authorized = new DebitFundsDTO(debit.operationId(), debit.accountId(), debit.cardId(),
                debit.amount(), debit.currency(), debit.sourceType(), debit.sourceRef(), reservationId,
                "terminal-a", 7L);

        TransactionDebit stored = service.register(authorized);

        assertThat(stored.reservationId()).isEqualTo(reservationId);
        assertThat(stored.deviceId()).isEqualTo("terminal-a");
        assertThat(stored.tokenVersion()).isEqualTo(7L);
        assertThat(service.register(authorized)).isEqualTo(stored);
        var changed = new DebitFundsDTO(authorized.operationId(), authorized.accountId(), authorized.cardId(),
                authorized.amount(), authorized.currency(), authorized.sourceType(), authorized.sourceRef(),
                reservationId, "terminal-b", 7L);
        assertThatThrownBy(() -> service.register(changed)).hasMessageContaining("conflict");
    }

    @Test
    void recordsAStableRejectionWhenOfflineAuthorizationIsUnavailableBeforeDebit() {
        TransactionDebit rejected = service.reject(debit, "OFFLINE_RESERVATION_UNAVAILABLE");

        assertThat(rejected.state()).isEqualTo(TransactionDebit.State.REJECTED);
        assertThat(rejected.accountReason()).isEqualTo("OFFLINE_RESERVATION_UNAVAILABLE");
        assertThat(service.reject(debit, "OFFLINE_RESERVATION_UNAVAILABLE")).isEqualTo(rejected);
        verify(risk, never()).evaluate(any());
        verify(account, never()).submitDebitCommand(any());
    }

    @Test
    void lostDebitResponseStaysUnknownAndRecoversUsingSameOperation() {
        service.register(debit);
        when(risk.evaluate(any())).thenReturn(Result.success(decision(RiskDecision.PASS)));
        when(account.submitDebitCommand(debit)).thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"));
        when(account.getDebitCommand(debit.operationId())).thenReturn(Result.success(posted()));
        when(risk.confirm(eq(debit.operationId()), any())).thenReturn(Result.success(
                new RiskDecisionVO(debit.operationId(), RiskDecision.PASS, "POSTED", 1, NOW, false)));

        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.DEBIT_PENDING);
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.DEBIT_UNKNOWN);
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.COMPLETED);
        verify(account).submitDebitCommand(debit);
        verify(account).getDebitCommand(debit.operationId());
    }

    @Test
    void unavailableRiskAndConfirmationNeverBecomeSuccess() {
        service.register(debit);
        when(risk.evaluate(any())).thenReturn(Result.failure("RISK_UNAVAILABLE", "timeout"),
                Result.success(decision(RiskDecision.PASS)));
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.RISK_PENDING);
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.DEBIT_PENDING);
        when(account.submitDebitCommand(debit)).thenReturn(Result.success(posted()));
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
        when(risk.confirm(eq(debit.operationId()), any())).thenReturn(Result.failure("RISK_UNAVAILABLE", "timeout"));
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
    }

    @Test
    void pendingOperationsAreDiscoverableAndRejectionsKeepTheirReason() {
        service.register(debit);
        String cursor = debit.operationId().substring(0, debit.operationId().length() - 1);
        assertThat(service.pendingAfter(cursor, 1000)).extracting(TransactionDebit::operationId).contains(debit.operationId());
        when(risk.evaluate(any())).thenReturn(Result.success(
                new RiskDecisionVO(debit.operationId(), RiskDecision.REJECT, "CARD_BLOCKED", 1, NOW, false)));
        TransactionDebit rejected = service.advance(debit.operationId());
        assertThat(rejected.state()).isEqualTo(TransactionDebit.State.REJECTED);
        assertThat(rejected.riskReason()).isEqualTo("CARD_BLOCKED");
        assertThat(service.pendingAfter(cursor, 1000)).extracting(TransactionDebit::operationId).doesNotContain(debit.operationId());
    }

    @Test
    void commandCanBeResentWithSameIdentityWhenLookupIsUnavailable() {
        service.register(debit);
        when(risk.evaluate(any())).thenReturn(Result.success(decision(RiskDecision.PASS)));
        when(account.submitDebitCommand(debit)).thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"), Result.success(posted()));
        when(account.getDebitCommand(debit.operationId())).thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"));
        service.advance(debit.operationId());
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.DEBIT_UNKNOWN);
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
        verify(account, org.mockito.Mockito.times(2)).submitDebitCommand(debit);
    }

    @Test
    void legacyUnknownOperationIsNeverResentAsANewCommand() {
        service.register(debit);
        jdbc.update("UPDATE transaction_debit SET account_protocol = 'LEGACY', state = 'DEBIT_UNKNOWN' WHERE operation_id = ?",
                debit.operationId());
        when(account.getOperation(debit.operationId())).thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"));
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.DEBIT_UNKNOWN);
        verify(account, never()).submitDebitCommand(any());
        verify(account, never()).debit(any());
    }

    @Test
    void accountRejectionWaitsForRiskReleaseAndKeepsReason() {
        service.register(debit);
        when(risk.evaluate(any())).thenReturn(Result.success(decision(RiskDecision.PASS)));
        when(account.submitDebitCommand(debit)).thenReturn(Result.success(new DebitCommandVO(debit.operationId(),
                debit.accountId(), debit.amount(), debit.currency(), DebitCommandStatus.REJECTED, "INSUFFICIENT_FUNDS", null)));
        when(risk.confirm(eq(debit.operationId()), any())).thenReturn(Result.failure("RISK_UNAVAILABLE", "timeout"),
                Result.success(new RiskDecisionVO(debit.operationId(), RiskDecision.REJECT, "DOWNSTREAM_FAILED", 1, NOW, false)));
        service.advance(debit.operationId());
        TransactionDebit rejected = service.advance(debit.operationId());
        assertThat(rejected.state()).isEqualTo(TransactionDebit.State.REJECTED_PENDING_CONFIRMATION);
        assertThat(rejected.accountReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.REJECTED_PENDING_CONFIRMATION);
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.REJECTED);
    }

    @Test
    void mismatchedAccountResponseRemainsUnknown() {
        service.register(debit);
        when(risk.evaluate(any())).thenReturn(Result.success(decision(RiskDecision.PASS)));
        var wrong = new DebitCommandVO(debit.operationId(), UUID.randomUUID(), debit.amount(), debit.currency(),
                DebitCommandStatus.POSTED, null, UUID.randomUUID());
        when(account.submitDebitCommand(debit)).thenReturn(Result.success(wrong));
        service.advance(debit.operationId());
        assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.DEBIT_UNKNOWN);
        verify(risk, never()).confirm(any(), any());
    }

    @Test
    void delayedDebitResponseCannotRollBackACompletedTransaction() throws Exception {
        service.register(debit);
        when(risk.evaluate(any())).thenReturn(Result.success(decision(RiskDecision.PASS)));
        service.advance(debit.operationId());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(account.submitDebitCommand(debit)).thenAnswer(invocation -> {
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test");
            return Result.success(posted());
        });
        when(account.getDebitCommand(debit.operationId())).thenReturn(Result.success(posted()));
        when(risk.confirm(eq(debit.operationId()), any())).thenReturn(Result.success(
                new RiskDecisionVO(debit.operationId(), RiskDecision.PASS, "POSTED", 1, NOW, false)));
        try (var executor = Executors.newSingleThreadExecutor()) {
            var delayed = executor.submit(() -> service.advance(debit.operationId()));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
            assertThat(service.advance(debit.operationId()).state()).isEqualTo(TransactionDebit.State.COMPLETED);
            release.countDown();
            assertThat(delayed.get(5, TimeUnit.SECONDS).state()).isEqualTo(TransactionDebit.State.COMPLETED);
        } finally {
            release.countDown();
        }
    }

    private RiskDecisionVO decision(RiskDecision value) {
        return new RiskDecisionVO(debit.operationId(), value, "test", 1, NOW, value == RiskDecision.PASS);
    }

    private DebitCommandVO posted() {
        return new DebitCommandVO(debit.operationId(), debit.accountId(), debit.amount(), debit.currency(),
                DebitCommandStatus.POSTED, null, UUID.randomUUID());
    }
}
