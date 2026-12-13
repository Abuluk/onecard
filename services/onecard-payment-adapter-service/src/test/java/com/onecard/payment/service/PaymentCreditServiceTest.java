package com.onecard.payment.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.mapper.PaymentCreditMapper;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionCreditOutcome;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.api.dto.TransactionCreditVO;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentCreditServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-23T01:00:00Z");
    private PaymentCreditService service;
    private AccountServiceClient account;
    private TransactionServiceClient transaction;
    private PaymentCreditConfirmationDTO request;

    @BeforeEach
    void setUp() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        account = mock(AccountServiceClient.class);
        transaction = mock(TransactionServiceClient.class);
        service = new PaymentCreditService(new PaymentCreditMapper(new JdbcTemplate(source)), account, transaction,
                Clock.fixed(NOW, ZoneOffset.UTC));
        request = new PaymentCreditConfirmationDTO("credit-1", UUID.randomUUID(), "5.00", PaymentCreditCurrency.CNY,
                "AGGREGATOR", "payment-1");
        when(transaction.submitCredit(any())).thenReturn(Result.success(
                new TransactionCreditVO(request.operationId(), "CREDIT_PENDING", null, null)));
    }

    @Test
    void adapterCreditsAccountThenReportsThePostedJournalToTransaction() {
        UUID journalId = UUID.randomUUID();
        when(account.getOperation(request.operationId())).thenReturn(Result.failure("NOT_FOUND", "not found"));
        when(account.credit(any())).thenReturn(Result.success(new AccountOperationVO(request.operationId(),
                request.accountId(), AccountOperationType.CREDIT, OperationStatus.POSTED, request.amount(),
                CurrencyCode.CNY, journalId)));
        when(transaction.recordCreditOutcome(eq(request.operationId()), any())).thenReturn(Result.success(
                new TransactionCreditVO(request.operationId(), "COMPLETED", journalId, null)));

        PaymentCredit result = service.submit(request);

        assertThat(result.state()).isEqualTo(PaymentCredit.State.COMPLETED);
        assertThat(result.accountJournalId()).isEqualTo(journalId);
        verify(account).credit(any());
        verify(transaction).recordCreditOutcome(eq(request.operationId()), any());
    }

    @Test
    void aLateCallbackRetryForACompletedOperationDoesNotPostTheAccountCreditAgain() {
        UUID journalId = UUID.randomUUID();
        when(account.getOperation(request.operationId())).thenReturn(Result.failure("NOT_FOUND", "not found"));
        when(account.credit(any())).thenReturn(Result.success(new AccountOperationVO(request.operationId(),
                request.accountId(), AccountOperationType.CREDIT, OperationStatus.POSTED, request.amount(),
                CurrencyCode.CNY, journalId)));
        when(transaction.recordCreditOutcome(eq(request.operationId()), any())).thenReturn(Result.success(
                new TransactionCreditVO(request.operationId(), "COMPLETED", journalId, null)));

        PaymentCredit first = service.submit(request);
        PaymentCredit repeated = service.submit(request);

        assertThat(first.state()).isEqualTo(PaymentCredit.State.COMPLETED);
        assertThat(repeated.state()).isEqualTo(PaymentCredit.State.COMPLETED);
        assertThat(repeated.accountJournalId()).isEqualTo(journalId);
        verify(account).credit(any());
        verify(transaction).submitCredit(any());
        verify(transaction).recordCreditOutcome(eq(request.operationId()), any());
    }

    @Test
    void accountUnknownResultIsRecoveredWithTheSameOperationId() {
        UUID journalId = UUID.randomUUID();
        when(account.getOperation(request.operationId())).thenReturn(
                Result.failure("ACCOUNT_UNAVAILABLE", "unresolved"),
                Result.success(new AccountOperationVO(request.operationId(), request.accountId(),
                        AccountOperationType.CREDIT, OperationStatus.POSTED, request.amount(), CurrencyCode.CNY,
                        journalId)));
        when(account.credit(any())).thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"));
        when(transaction.recordCreditOutcome(eq(request.operationId()), any())).thenReturn(Result.success(
                new TransactionCreditVO(request.operationId(), "CREDIT_UNKNOWN", null, "ACCOUNT_UNAVAILABLE")),
                Result.success(new TransactionCreditVO(request.operationId(), "COMPLETED", journalId, null)));

        assertThat(service.submit(request).state()).isEqualTo(PaymentCredit.State.ACCOUNT_UNKNOWN);
        ArgumentCaptor<TransactionCreditOutcomeDTO> outcome = ArgumentCaptor.forClass(TransactionCreditOutcomeDTO.class);
        verify(transaction).recordCreditOutcome(eq(request.operationId()), outcome.capture());
        assertThat(outcome.getValue().outcome()).isEqualTo(TransactionCreditOutcome.UNKNOWN);
        assertThat(outcome.getValue().reason()).isEqualTo("ACCOUNT_UNAVAILABLE");
        assertThat(service.advance(request.operationId()).state()).isEqualTo(PaymentCredit.State.COMPLETED);
        verify(account).credit(any());
    }

    @Test
    void transactionResultDeliveryFailureKeepsPostedAccountForRetry() {
        UUID journalId = UUID.randomUUID();
        when(account.getOperation(request.operationId())).thenReturn(Result.success(new AccountOperationVO(
                request.operationId(), request.accountId(), AccountOperationType.CREDIT, OperationStatus.POSTED,
                request.amount(), CurrencyCode.CNY, journalId)));
        when(transaction.recordCreditOutcome(eq(request.operationId()), any()))
                .thenReturn(Result.failure("TRANSACTION_UNAVAILABLE", "retry"), Result.success(
                        new TransactionCreditVO(request.operationId(), "COMPLETED", journalId, null)));

        assertThat(service.submit(request).state()).isEqualTo(PaymentCredit.State.ACCOUNT_POSTED);
        assertThat(service.advance(request.operationId()).state()).isEqualTo(PaymentCredit.State.COMPLETED);
    }
}
