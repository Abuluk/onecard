package com.onecard.transaction.service;

import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionCreditOutcome;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.api.dto.TransactionCurrencyCode;
import com.onecard.transaction.entity.TransactionCredit;
import com.onecard.transaction.mapper.TransactionCreditMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionCreditServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-22T01:00:00Z");
    private TransactionCreditService service;
    private TransactionCreditDTO credit;

    @BeforeEach
    void setUp() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        service = new TransactionCreditService(new TransactionCreditMapper(new JdbcTemplate(source)),
                Clock.fixed(NOW, ZoneOffset.UTC));
        credit = new TransactionCreditDTO("credit-1", UUID.randomUUID(), "5.00", TransactionCurrencyCode.CNY,
                "AGGREGATOR", "payment-1");
    }

    @Test
    void submitOnlyStoresIntentAndPostedOutcomeCompletesIt() {
        assertThat(service.submit(credit).state()).isEqualTo(TransactionCredit.State.CREDIT_PENDING);
        var posted = new TransactionCreditOutcomeDTO(credit.accountId(), TransactionCurrencyCode.CNY,
                TransactionCreditOutcome.POSTED, UUID.randomUUID(), null);

        TransactionCredit completed = service.recordOutcome(credit.operationId(), posted);

        assertThat(completed.state()).isEqualTo(TransactionCredit.State.COMPLETED);
        assertThat(completed.journalId()).isEqualTo(posted.journalId());
        assertThat(service.recordOutcome(credit.operationId(), posted).state()).isEqualTo(TransactionCredit.State.COMPLETED);
    }

    @Test
    void unknownOutcomeRemainsQueryableAndCanConvergeWithTheSameOperationId() {
        service.submit(credit);
        var unknown = new TransactionCreditOutcomeDTO(credit.accountId(), TransactionCurrencyCode.CNY,
                TransactionCreditOutcome.UNKNOWN, null, "ACCOUNT_UNAVAILABLE");
        assertThat(service.recordOutcome(credit.operationId(), unknown).state())
                .isEqualTo(TransactionCredit.State.CREDIT_UNKNOWN);

        var posted = new TransactionCreditOutcomeDTO(credit.accountId(), TransactionCurrencyCode.CNY,
                TransactionCreditOutcome.POSTED, UUID.randomUUID(), null);
        TransactionCredit completed = service.recordOutcome(credit.operationId(), posted);
        assertThat(completed.state()).isEqualTo(TransactionCredit.State.COMPLETED);
        assertThat(completed.accountReason()).isNull();
    }

    @Test
    void conflictingIntentAndOutcomeAreRejected() {
        service.submit(credit);
        var changed = new TransactionCreditDTO(credit.operationId(), credit.accountId(), "6.00",
                TransactionCurrencyCode.CNY, credit.sourceType(), credit.sourceRef());
        assertThatThrownBy(() -> service.submit(changed)).hasMessageContaining("conflict");

        var mismatch = new TransactionCreditOutcomeDTO(UUID.randomUUID(), TransactionCurrencyCode.CNY,
                TransactionCreditOutcome.POSTED, UUID.randomUUID(), null);
        assertThatThrownBy(() -> service.recordOutcome(credit.operationId(), mismatch))
                .hasMessageContaining("does not match");
    }

    @Test
    void rejectedOutcomeIsTerminalAndCannotBeReplacedByPostedResult() {
        service.submit(credit);
        var rejected = new TransactionCreditOutcomeDTO(credit.accountId(), TransactionCurrencyCode.CNY,
                TransactionCreditOutcome.REJECTED, null, "ACCOUNT_CLOSED");
        assertThat(service.recordOutcome(credit.operationId(), rejected).state())
                .isEqualTo(TransactionCredit.State.REJECTED);
        var posted = new TransactionCreditOutcomeDTO(credit.accountId(), TransactionCurrencyCode.CNY,
                TransactionCreditOutcome.POSTED, UUID.randomUUID(), null);
        assertThatThrownBy(() -> service.recordOutcome(credit.operationId(), posted))
                .hasMessageContaining("terminal");
    }
}
