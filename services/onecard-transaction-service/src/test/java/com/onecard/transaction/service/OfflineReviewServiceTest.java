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
import com.onecard.transaction.mapper.OfflineTransactionMapper;
import java.time.Instant;
import java.util.UUID;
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

class OfflineReviewServiceTest {
    private AccountServiceClient account;
    private TransactionRiskGate risk;
    private OfflineReviewService service;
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
        mapper = new OfflineTransactionMapper(new JdbcTemplate(source));
        service = new OfflineReviewService(mapper, account, risk);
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

    private ReservationVO reservation(UUID accountId, ReservationStatus status) {
        return new ReservationVO(request.reservationId(), accountId, request.cardId(), request.terminalId(),
                "6.00", "6.00", CurrencyCode.CNY, request.tokenVersion(), Instant.parse("2026-11-20T02:00:00Z"), status);
    }
}
