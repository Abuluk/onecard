package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.common.result.Result;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.transaction.dto.OfflineAcceptedDTO;
import com.onecard.transaction.entity.OfflineTransaction;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.mapper.OfflineTransactionMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.aop.framework.ProxyFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfflineReviewServiceTest {
    private AccountServiceClient account;
    private TransactionRiskGate risk;
    private OfflineReviewService service;
    private TransactionDebitService online;
    private OfflineTransactionMapper mapper;
    private OfflineAcceptedDTO request;

    @BeforeEach
    void setUp() {
        String databaseUrl = System.getenv("ONECARD_OFFLINE_REVIEW_TEST_URL");
        var source = databaseUrl == null
                ? new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")
                : new DriverManagerDataSource(databaseUrl, System.getenv("ONECARD_OFFLINE_REVIEW_TEST_USER"),
                        System.getenv("ONECARD_OFFLINE_REVIEW_TEST_PASSWORD"));
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        account = mock(AccountServiceClient.class);
        risk = mock(TransactionRiskGate.class);
        online = mock(TransactionDebitService.class);
        mapper = new OfflineTransactionMapper(new JdbcTemplate(source));
        var target = new OfflineReviewService(mapper, account, risk, online);
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(source), new AnnotationTransactionAttributeSource()));
        service = (OfflineReviewService) proxy.getProxy();
        request = new OfflineAcceptedDTO(UUID.randomUUID().toString(), "campus", UUID.randomUUID().toString(), 1L, UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), "2.00", CurrencyCode.CNY, 3L,
                Instant.parse("2026-11-19T02:00:00Z"));
    }

    @Test
    void acceptedRecordIsDurableAndIdentityCannotBeReused() {
        assertThat(service.register(request).state()).isEqualTo(OfflineTransaction.State.HOLD_PENDING);
        assertThat(service.register(request)).isEqualTo(service.register(request));
        var changed = new OfflineAcceptedDTO(request.operationId(), request.tenantId(), request.terminalId(),
                request.localSequence(), request.reservationId(), request.accountId(), request.cardId(), "3.00",
                request.currency(), request.tokenVersion(), request.occurredAt());
        assertThatThrownBy(() -> service.register(changed)).hasMessageContaining("conflict");
        var replay = new OfflineAcceptedDTO(UUID.randomUUID().toString(), request.tenantId(), request.terminalId(),
                request.localSequence(), request.reservationId(), request.accountId(), request.cardId(), request.amount(),
                request.currency(), request.tokenVersion(), request.occurredAt());
        assertThatThrownBy(() -> service.register(replay)).hasMessageContaining("conflict");
        verify(account, never()).settleReservation(any(), any());
    }

    @Test
    void onlineReservationAuthorizationRequiresTheMatchingAvailableDevicePool() {
        when(account.getReservation(request.reservationId()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));

        service.validateReservationAuthorization(request);

        when(account.getReservation(request.reservationId()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        assertThatThrownBy(() -> service.validateReservationAuthorization(request))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("Offline reservation");
        var expired = new ReservationVO(request.reservationId(), request.accountId(), request.cardId(),
                request.terminalId(), "6.00", "6.00", CurrencyCode.CNY, request.tokenVersion(),
                Instant.now().minusSeconds(1), ReservationStatus.ACTIVE);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(expired));
        assertThatThrownBy(() -> service.validateReservationAuthorization(request))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("Offline reservation");
    }

    @Test
    void onlineReservationReconciliationWaitsForOnlineTerminalStateThenReleasesOnce() {
        when(online.find(request.operationId())).thenReturn(new TransactionDebit(request.operationId(), request.accountId(),
                request.cardId(), new BigDecimal(request.amount()), request.currency(), "DEVICE_CONSUMPTION",
                request.operationId(), request.occurredAt(), TransactionDebit.State.COMPLETED, UUID.randomUUID(),
                null, TransactionDebit.AccountProtocol.COMMAND, null));
        assertThat(service.registerOnlineReconciliation(request).state())
                .isEqualTo(OfflineTransaction.State.ONLINE_PENDING);
        when(account.getReservation(request.reservationId())).thenReturn(
                Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.releaseReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.PARTIALLY_CLOSED,
                        "4.00")));

        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.RECONCILED);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.RECONCILED);
        verify(account).releaseReservation(eq(request.reservationId()), any());
    }

    @Test
    void reconcilesAnOnlineRejectionAsCompensatedAfterReleasingItsReservation() {
        when(online.find(request.operationId())).thenReturn(new TransactionDebit(request.operationId(), request.accountId(),
                request.cardId(), new BigDecimal(request.amount()), request.currency(), "DEVICE_CONSUMPTION",
                request.operationId(), request.occurredAt(), TransactionDebit.State.REJECTED, null,
                null, TransactionDebit.AccountProtocol.COMMAND, "ACCOUNT_REJECTED"));
        when(account.getReservation(request.reservationId())).thenReturn(
                Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.releaseReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.PARTIALLY_CLOSED,
                        "4.00")));
        service.registerOnlineReconciliation(request);

        OfflineTransaction result = service.advance(request.operationId());

        assertThat(result.state()).isEqualTo(OfflineTransaction.State.REJECTED_RECONCILED);
        verify(account).releaseReservation(eq(request.reservationId()), any());
    }

    @Test
    void onlineReservationReconciliationRemainsPendingWhileOnlineOutcomeIsUnknown() {
        when(online.find(request.operationId())).thenReturn(new TransactionDebit(request.operationId(), request.accountId(),
                request.cardId(), new BigDecimal(request.amount()), request.currency(), "DEVICE_CONSUMPTION",
                request.operationId(), request.occurredAt(), TransactionDebit.State.DEBIT_UNKNOWN, null,
                null, TransactionDebit.AccountProtocol.COMMAND, null));

        assertThat(service.registerOnlineReconciliation(request).state())
                .isEqualTo(OfflineTransaction.State.ONLINE_PENDING);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.ONLINE_PENDING);
        verify(account, never()).releaseReservation(any(), any());
    }

    @Test
    void onlineReservationReconciliationWaitsForConfirmedRemainingAmount() {
        when(online.find(request.operationId())).thenReturn(new TransactionDebit(request.operationId(), request.accountId(),
                request.cardId(), new BigDecimal(request.amount()), request.currency(), "DEVICE_CONSUMPTION",
                request.operationId(), request.occurredAt(), TransactionDebit.State.COMPLETED, UUID.randomUUID(),
                null, TransactionDebit.AccountProtocol.COMMAND, null));
        when(account.getReservation(request.reservationId())).thenReturn(
                Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.releaseReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE, "6.00")));
        service.registerOnlineReconciliation(request);

        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.ONLINE_PENDING);
    }

    @Test
    void separateOfflineTransactionsCanReleaseSharesOfOneReservation() {
        var completed = new TransactionDebit(request.operationId(), request.accountId(), request.cardId(),
                new BigDecimal(request.amount()), request.currency(), "DEVICE_CONSUMPTION", request.operationId(),
                request.occurredAt(), TransactionDebit.State.COMPLETED, UUID.randomUUID(), null,
                TransactionDebit.AccountProtocol.COMMAND, null);
        var secondRequest = new OfflineAcceptedDTO("offline-second", request.tenantId(), request.terminalId(), 2L,
                request.reservationId(), request.accountId(), request.cardId(), request.amount(), request.currency(),
                request.tokenVersion(), request.occurredAt());
        var secondCompleted = new TransactionDebit(secondRequest.operationId(), secondRequest.accountId(),
                secondRequest.cardId(), new BigDecimal(secondRequest.amount()), secondRequest.currency(),
                "DEVICE_CONSUMPTION", secondRequest.operationId(), secondRequest.occurredAt(),
                TransactionDebit.State.COMPLETED, UUID.randomUUID(), null, TransactionDebit.AccountProtocol.COMMAND, null);
        when(online.find(request.operationId())).thenReturn(completed);
        when(online.find(secondRequest.operationId())).thenReturn(secondCompleted);
        when(account.getReservation(request.reservationId())).thenReturn(
                Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)),
                Result.success(reservation(request.accountId(), ReservationStatus.PARTIALLY_CLOSED, "4.00")));
        when(account.releaseReservation(eq(request.reservationId()), any())).thenReturn(
                Result.success(reservation(request.accountId(), ReservationStatus.PARTIALLY_CLOSED, "4.00")),
                Result.success(reservation(request.accountId(), ReservationStatus.PARTIALLY_CLOSED, "2.00")));
        service.registerOnlineReconciliation(request);
        service.registerOnlineReconciliation(secondRequest);

        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.RECONCILED);
        assertThat(service.advance(secondRequest.operationId()).state()).isEqualTo(OfflineTransaction.State.RECONCILED);

        var releases = org.mockito.ArgumentCaptor.forClass(com.onecard.account.api.dto.ReleaseReservationDTO.class);
        verify(account, org.mockito.Mockito.times(2)).releaseReservation(eq(request.reservationId()), releases.capture());
        assertThat(releases.getAllValues()).extracting(com.onecard.account.api.dto.ReleaseReservationDTO::operationId)
                .doesNotHaveDuplicates();
    }

    @Test
    void unavailableOrMismatchedReservationNeverModifiesAccount() {
        service.register(request);
        when(account.getReservation(request.reservationId())).thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"),
                Result.success(reservation(UUID.randomUUID(), ReservationStatus.ACTIVE)));
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.HOLD_PENDING);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.HOLD_PENDING);
        verify(account, never()).settleReservation(any(), any());
    }

    @Test
    void confirmedHoldRemainsInReviewAndRetryDoesNotSettleTwice() {
        service.register(request);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.settleReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        when(risk.evaluate(any())).thenReturn(Result.success(new RiskDecisionVO(request.operationId(),
                RiskDecision.NEED_REVIEW, "DEVICE_EVIDENCE_UNVERIFIED", 1, request.occurredAt(), false)));
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.RISK_PENDING);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.NEED_REVIEW);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.NEED_REVIEW);
        verify(account).settleReservation(eq(request.reservationId()), any());
    }

    @Test
    void riskOutageAfterHoldKeepsTheAcceptedRecordPending() {
        service.register(request);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.settleReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        when(risk.evaluate(any())).thenReturn(Result.failure("RISK_UNAVAILABLE", "timeout"));
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.RISK_PENDING);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.RISK_PENDING);
        assertThat(service.pendingAfter("", 1000)).extracting(OfflineTransaction::operationId).contains(request.operationId());
        verify(account).settleReservation(eq(request.reservationId()), any());
    }

    @Test
    void lostHoldResponseIsRetriedWithTheSameAccountOperation() {
        service.register(request);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)),
                Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        when(account.settleReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"),
                        Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.HOLD_PENDING);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(OfflineTransaction.State.RISK_PENDING);
        var capture = org.mockito.ArgumentCaptor.forClass(com.onecard.account.api.dto.SettleReservationDTO.class);
        verify(account, org.mockito.Mockito.times(2)).settleReservation(eq(request.reservationId()), capture.capture());
        assertThat(capture.getAllValues()).hasSize(2).allSatisfy(value -> {
            assertThat(value.operationId()).isEqualTo(request.operationId());
            assertThat(value.decision()).isEqualTo(com.onecard.account.api.dto.ReservationDecision.NEED_REVIEW);
        });
    }

    @Test
    void expiredOfflineRecoveryLeaseCanBeReclaimedAndOldWorkerIsFenced() {
        service.register(request);
        Instant now = Instant.parse("2026-11-19T03:00:00Z");
        assertThat(mapper.claimRecovery(request.operationId(), now, now.plusSeconds(30))).isTrue();
        assertThat(mapper.claimRecovery(request.operationId(), now, now.plusSeconds(30))).isFalse();
        assertThat(mapper.claimRecovery(request.operationId(), now.plusSeconds(31), now.plusSeconds(61))).isTrue();
        assertThat(mapper.completeRecovery(request.operationId(), now.plusSeconds(30), now)).isFalse();
    }

    @Test
    void approvedAccountReviewIsRecordedOnceAndRejectsConflictingEvidence() {
        service.register(request);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.settleReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        when(risk.evaluate(any())).thenReturn(Result.success(new RiskDecisionVO(request.operationId(),
                RiskDecision.NEED_REVIEW, "DEVICE_EVIDENCE_UNVERIFIED", 1, request.occurredAt(), false)));
        service.advance(request.operationId());
        service.advance(request.operationId());
        UUID journal = UUID.randomUUID();
        var event = new com.onecard.transaction.dto.OfflineReviewResultDTO("event-1", "review-op-1",
                request.operationId(), request.reservationId(), new java.math.BigDecimal(request.amount()),
                com.onecard.transaction.dto.OfflineReviewResultDTO.Decision.APPROVED, journal);
        assertThat(service.applyReviewResult(event).state()).isEqualTo(OfflineTransaction.State.POSTED);
        assertThat(service.applyReviewResult(event).state()).isEqualTo(OfflineTransaction.State.POSTED);
        var changed = new com.onecard.transaction.dto.OfflineReviewResultDTO("event-1", "review-op-1",
                request.operationId(), request.reservationId(), new java.math.BigDecimal("3.00"),
                com.onecard.transaction.dto.OfflineReviewResultDTO.Decision.APPROVED, journal);
        assertThatThrownBy(() -> service.applyReviewResult(changed)).hasMessageContaining("conflict");
    }

    @Test
    void reviewEventBeforeRiskDecisionIsRetriedWithoutBeingConsumed() {
        service.register(request);
        var event = new com.onecard.transaction.dto.OfflineReviewResultDTO("event-early", "review-op",
                request.operationId(), request.reservationId(), new java.math.BigDecimal(request.amount()),
                com.onecard.transaction.dto.OfflineReviewResultDTO.Decision.COMPENSATING, null);
        assertThatThrownBy(() -> service.applyReviewResult(event)).hasMessageContaining("not ready");
        assertThat(service.pendingAfter("", 1000)).extracting(OfflineTransaction::operationId).contains(request.operationId());
    }

    @Test
    void concurrentDuplicateReviewEventsProduceOneResult() throws Exception {
        service.register(request);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.settleReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        when(risk.evaluate(any())).thenReturn(Result.success(new RiskDecisionVO(request.operationId(),
                RiskDecision.NEED_REVIEW, "DEVICE_EVIDENCE_UNVERIFIED", 1, request.occurredAt(), false)));
        service.advance(request.operationId());
        service.advance(request.operationId());
        var event = new com.onecard.transaction.dto.OfflineReviewResultDTO("concurrent-event", "review-op",
                request.operationId(), request.reservationId(), new java.math.BigDecimal(request.amount()),
                com.onecard.transaction.dto.OfflineReviewResultDTO.Decision.COMPENSATING, null);
        var ready = new java.util.concurrent.CountDownLatch(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { ready.countDown(); start.await(); return service.applyReviewResult(event); });
            var second = executor.submit(() -> { ready.countDown(); start.await(); return service.applyReviewResult(event); });
            assertThat(ready.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(20, java.util.concurrent.TimeUnit.SECONDS).state()).isEqualTo(OfflineTransaction.State.COMPENSATING);
            assertThat(second.get(20, java.util.concurrent.TimeUnit.SECONDS).state()).isEqualTo(OfflineTransaction.State.COMPENSATING);
        }
    }

    @Test
    void compensationWaitsForRejectionThenClosesOnceWithoutErasingIt() {
        service.register(request);
        when(account.getReservation(request.reservationId())).thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.ACTIVE)));
        when(account.settleReservation(eq(request.reservationId()), any()))
                .thenReturn(Result.success(reservation(request.accountId(), ReservationStatus.NEED_REVIEW)));
        when(risk.evaluate(any())).thenReturn(Result.success(new RiskDecisionVO(request.operationId(),
                RiskDecision.NEED_REVIEW, "DEVICE_EVIDENCE_UNVERIFIED", 1, request.occurredAt(), false)));
        service.advance(request.operationId());
        service.advance(request.operationId());
        var compensation = new com.onecard.transaction.dto.OfflineReviewResultDTO("comp-event", "comp-op",
                request.operationId(), request.reservationId(), new java.math.BigDecimal(request.amount()),
                com.onecard.transaction.dto.OfflineReviewResultDTO.Decision.COMPENSATED, UUID.randomUUID());
        assertThatThrownBy(() -> service.applyReviewResult(compensation)).hasMessageContaining("not ready");
        var rejection = new com.onecard.transaction.dto.OfflineReviewResultDTO("reject-event", "reject-op",
                request.operationId(), request.reservationId(), new java.math.BigDecimal(request.amount()),
                com.onecard.transaction.dto.OfflineReviewResultDTO.Decision.COMPENSATING, null);
        service.applyReviewResult(rejection);
        assertThat(service.applyReviewResult(compensation).state()).isEqualTo(OfflineTransaction.State.COMPENSATED);
        assertThat(service.applyReviewResult(compensation).state()).isEqualTo(OfflineTransaction.State.COMPENSATED);
        assertThat(service.applyReviewResult(rejection).state()).isEqualTo(OfflineTransaction.State.COMPENSATED);
        assertThat(mapper.findReviewResult("reject-event")).isEqualTo(rejection);
        assertThat(mapper.findReviewResult("comp-event", true)).isEqualTo(compensation);
    }

    private ReservationVO reservation(UUID accountId, ReservationStatus status) {
        return reservation(accountId, status, "6.00");
    }

    private ReservationVO reservation(UUID accountId, ReservationStatus status, String remainingAmount) {
        return new ReservationVO(request.reservationId(), accountId, request.cardId(), request.terminalId(),
                "6.00", remainingAmount, CurrencyCode.CNY, request.tokenVersion(),
                Instant.parse("2030-11-20T02:00:00Z"), status);
    }
}
