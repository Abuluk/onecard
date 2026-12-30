package com.onecard.account;

import com.onecard.account.service.AccountDomainService;
import com.onecard.account.service.AccountLedgerReconciliationService;
import com.onecard.account.service.AccountOutboxRelay;
import com.onecard.account.service.AccountEventPublisher;
import com.onecard.account.dto.ReviewHoldDTO;
import com.onecard.account.dto.CompensateHoldDTO;
import com.onecard.account.mapper.AccountReviewHoldMapper;

import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.AccountJournalSnapshotQuery;
import com.onecard.common.exception.BizException;
import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.ChangeAccountStatusDTO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.account.api.dto.ReservationDecision;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReverseFundsDTO;
import com.onecard.account.api.dto.ReverseCreditFundsDTO;
import com.onecard.account.api.dto.SettleReservationDTO;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class AccountLedgerIntegrationTest {

    private static final String DATABASE_URL = System.getenv().getOrDefault("ONECARD_ACCOUNT_LEDGER_IT_URL",
            "jdbc:h2:mem:account_ledger_it;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=TRUE");

    @Autowired
    private AccountDomainService accountService;

    @Autowired
    private AccountLedgerReconciliationService reconciliationService;

    @Autowired
    private com.onecard.account.service.AccountPostedSpendingService postedSpending;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> DATABASE_URL);
        registry.add("spring.datasource.username", () -> System.getenv()
                .getOrDefault("ONECARD_ACCOUNT_LEDGER_IT_USERNAME", "sa"));
        registry.add("spring.datasource.password", () -> System.getenv()
                .getOrDefault("ONECARD_ACCOUNT_LEDGER_IT_PASSWORD", ""));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.flyway.table", () -> "flyway_account_business_v1");
        registry.add("spring.flyway.schemas", () -> System.getenv()
                .getOrDefault("ONECARD_ACCOUNT_LEDGER_IT_SCHEMA", "PUBLIC"));
        registry.add("spring.flyway.default-schema", () -> System.getenv()
                .getOrDefault("ONECARD_ACCOUNT_LEDGER_IT_SCHEMA", "PUBLIC"));
        registry.add("spring.flyway.create-schemas", () -> false);
        registry.add("onecard.security.issuer-uri", () -> "http://issuer.test/realms/onecard-dev");
        registry.add("onecard.security.audience", () -> "onecard-account-service");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> "http://127.0.0.1:1/jwks");
    }

    @BeforeEach
    void clearBusinessData() {
        jdbc.update("DELETE FROM account_outbox");
        jdbc.update("DELETE FROM account_closure_refund_guard");
        jdbc.update("DELETE FROM account_audit");
        jdbc.update("DELETE FROM account_review_hold");
        jdbc.update("DELETE FROM account_reservation");
        jdbc.update("DELETE FROM account_journal_line");
        jdbc.update("DELETE FROM account_journal");
        jdbc.update("DELETE FROM account_operation");
        jdbc.update("DELETE FROM account_card");
        jdbc.update("DELETE FROM account_balance");
        jdbc.update("DELETE FROM ledger_account WHERE account_id IS NOT NULL");
        jdbc.update("DELETE FROM card_record");
        jdbc.update("DELETE FROM account_record");
    }

    @Test
    void closureRefundHoldsOnlyUnusedOriginalFundsAndBlocksConcurrentSpending() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        UUID paymentId = UUID.randomUUID();
        accountService.credit(new CreditFundsDTO("closure-credit", account.accountId(), "100.00", CurrencyCode.CNY,
                "PAYMENT_CHANNEL", "PAYMENT_INTENT:" + paymentId), "payment-adapter");
        accountService.debit(new DebitFundsDTO("closure-spend", account.accountId(), card.cardId(), "35.00",
                CurrencyCode.CNY, "SALE", "closure-sale"), "transaction");
        assertThat(closureRefunds.limit(account.accountId(), paymentId).unusedAmount()).isEqualTo("65.00");
        var tooMuch = new com.onecard.account.api.dto.PrepareClosureRefundDTO(paymentId, "closure-excess", "closure-credit", "100.00");
        assertThat(closureRefunds.prepare(account.accountId(), tooMuch).failureCode()).isEqualTo("CLOSURE_REFUND_EXCEEDS_UNUSED");
        var exact = new com.onecard.account.api.dto.PrepareClosureRefundDTO(paymentId, "closure-refund", "closure-credit", "65.00");
        assertThat(closureRefunds.prepare(account.accountId(), exact).prepared()).isTrue();
        assertThat(closureRefunds.prepare(account.accountId(), exact).prepared()).isTrue();
        var attemptedDebit = accountService.debitCommand(new DebitFundsDTO("while-refunding", account.accountId(), card.cardId(),
                "1.00", CurrencyCode.CNY, "SALE", "held-sale"), "transaction");
        assertThat(attemptedDebit.reason()).isEqualTo("ACCOUNT_CLOSURE_REFUND_PENDING");
        var reversal = new ReverseCreditFundsDTO("closure-refund", account.accountId(), "closure-credit",
                "65.00", CurrencyCode.CNY, "ACCOUNT_CLOSURE_REFUND", "closure-1", "Closing account");
        var refunded = accountService.reverseCredit(reversal, "payment-adapter");
        assertThat(accountService.reverseCredit(reversal, "payment-adapter")).isEqualTo(refunded);
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("0.00");
        assertThat(closureRefunds.limit(account.accountId(), paymentId).unusedAmount()).isEqualTo("0.00");
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.onecard.account.service.AccountClosureRefundService closureRefunds;

    @Test
    void postedSpendingUsesWindowBoundariesAndDeductsOnlyConfirmedReversals() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("window-credit", account.accountId(), "90.00", CurrencyCode.CNY,
                "TOP_UP", "window-top-up"), "payment-adapter");
        accountService.debit(new DebitFundsDTO("window-first", account.accountId(), card.cardId(), "25.00",
                CurrencyCode.CNY, "SALE", "window-first"), "transaction");
        accountService.debit(new DebitFundsDTO("window-second", account.accountId(), card.cardId(), "40.00",
                CurrencyCode.CNY, "SALE", "window-second"), "transaction");
        accountService.reverse(reverse("window-reverse", account.accountId(), "window-second", "10.00", "window-refund"),
                "transaction");
        Instant cutoff = Instant.parse("2026-12-29T10:00:00Z");
        jdbc.update("UPDATE account_journal SET created_at = ? WHERE operation_id = ?",
                java.sql.Timestamp.from(cutoff.minusSeconds(7 * 86400)), "window-first");
        jdbc.update("UPDATE account_journal SET created_at = ? WHERE operation_id = ?",
                java.sql.Timestamp.from(cutoff.minusSeconds(3600)), "window-second");
        jdbc.update("UPDATE account_journal SET created_at = ? WHERE operation_id = ?",
                java.sql.Timestamp.from(cutoff.minusSeconds(60)), "window-reverse");

        var totals = postedSpending.totals(account.accountId(),
                new com.onecard.account.api.dto.AccountPostedSpendingQuery(cutoff, List.of(1, 7)));
        assertThat(totals.amountsByDays().get(1)).isEqualByComparingTo("30.00");
        assertThat(totals.amountsByDays().get(7)).isEqualByComparingTo("55.00");
        var beforeLastDebit = postedSpending.totals(account.accountId(),
                new com.onecard.account.api.dto.AccountPostedSpendingQuery(cutoff.minusSeconds(3600), List.of(7)));
        assertThat(beforeLastDebit.amountsByDays().get(7)).isEqualByComparingTo("25.00");
    }

    @Test
    void returnsConnectionsToThePoolAfterSuccessfulAndFailedQueries() {
        assertThat(jdbc.getDataSource()).isInstanceOf(HikariDataSource.class);
        var pool = ((HikariDataSource) jdbc.getDataSource()).getHikariPoolMXBean();
        int activeConnectionsBefore = pool.getActiveConnections();

        var account = createAccount();
        accountService.getBalance(account.accountId());
        assertThatThrownBy(() -> jdbc.queryForObject(
                "SELECT id FROM connection_leak_probe_missing_table", Integer.class))
                .isInstanceOf(DataAccessException.class);

        assertThat(pool.getActiveConnections()).isEqualTo(activeConnectionsBefore);
        assertThat(pool.getThreadsAwaitingConnection()).isZero();
    }

    @Test
    void returnsTheCommittedResultWhenTheCallerRetriesAfterLosingTheResponse() {
        var account = createAccount();
        var credit = new CreditFundsDTO("credit-1", account.accountId(), "12.30", CurrencyCode.CNY,
                "TOP_UP", "top-up-1");

        // The first transaction commits, but its result is discarded to model a lost response.
        accountService.credit(credit, "payment-adapter");
        AccountOperationVO retry = accountService.credit(credit, "payment-adapter");

        assertThat(retry).isEqualTo(accountService.getOperation("credit-1"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT SUM(debit_amount) FROM account_journal_line WHERE journal_id = ?",
                BigDecimal.class, retry.journalId().toString())).isEqualByComparingTo("12.30");
        assertThat(jdbc.queryForObject(
                "SELECT SUM(credit_amount) FROM account_journal_line WHERE journal_id = ?",
                BigDecimal.class, retry.journalId().toString())).isEqualByComparingTo("12.30");
        assertThat(jdbc.queryForObject(
                "SELECT available_balance FROM account_balance WHERE account_id = ?",
                BigDecimal.class, account.accountId().toString())).isEqualByComparingTo("12.30");

        var changedRequest = new CreditFundsDTO("credit-1", account.accountId(), "12.31", CurrencyCode.CNY,
                "TOP_UP", "top-up-1");
        assertThatThrownBy(() -> accountService.credit(changedRequest, "payment-adapter"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode().value())
                        .isEqualTo(409));

        var duplicateSource = new CreditFundsDTO("credit-duplicate-source", account.accountId(), "1.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-1");
        assertThatThrownBy(() -> accountService.credit(duplicateSource, "payment-adapter"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_operation WHERE operation_id = ?",
                Integer.class, "credit-duplicate-source")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox", Integer.class)).isEqualTo(2);
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("12.30");
    }

    @Test
    void createsAnAccountWithTheKeycloakSubjectUuidAndKeepsTheIdentityOnRetry() {
        UUID accountId = UUID.randomUUID();
        CreateAccountDTO request = new CreateAccountDTO("account-provisioning-1", "LOCAL", "student-1001",
                CurrencyCode.CNY);

        var created = accountService.createAccount(accountId, request, "user:admin-1");
        var retried = accountService.createAccount(accountId, request, "user:admin-1");

        assertThat(created.accountId()).isEqualTo(accountId);
        assertThat(retried).isEqualTo(created);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_record WHERE account_id = ?", Integer.class,
                accountId.toString())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_audit WHERE operation_id = ?", Integer.class,
                request.operationId())).isEqualTo(1);
    }

    @Test
    void rollsBackAndPreservesNonUniqueDatabaseConstraintFailures() {
        assertThatThrownBy(() -> accountService.createAccount(new CreateAccountDTO(
                "invalid-subject-account", "campus-directory", null, CurrencyCode.CNY), "card-admin"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_operation WHERE operation_id = ?",
                Integer.class, "invalid-subject-account")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_record", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox", Integer.class)).isZero();
    }

    @Test
    void accountOutboxEventsDoNotIncludeExternalSubjectReferences() {
        String subjectRef = "private-subject-reference";
        var account = accountService.createAccount(new CreateAccountDTO(
                "privacy-account-create", "campus-directory", subjectRef, CurrencyCode.CNY), "card-admin");

        String createdPayload = jdbc.queryForObject("SELECT payload FROM account_outbox WHERE operation_id = ?",
                String.class, "privacy-account-create");
        assertThat(createdPayload).contains(account.accountId().toString(), "ACTIVE").doesNotContain(subjectRef);

        accountService.changeAccountStatus(account.accountId(), new ChangeAccountStatusDTO(
                "privacy-account-freeze", AccountStatus.FROZEN, "Review"), "card-admin");
        String changedPayload = jdbc.queryForObject("SELECT payload FROM account_outbox WHERE operation_id = ?",
                String.class, "privacy-account-freeze");
        assertThat(changedPayload).contains(account.accountId().toString(), "FROZEN").doesNotContain(subjectRef);
    }

    @Test
    void readsPostedJournalsInStablePagesWithTheirLedgerLines() {
        var account = createAccount();
        accountService.credit(new CreditFundsDTO("snapshot-credit-1", account.accountId(), "3.25",
                CurrencyCode.CNY, "TOP_UP", "snapshot-source-1"), "payment-adapter");
        accountService.credit(new CreditFundsDTO("snapshot-credit-2", account.accountId(), "4.75",
                CurrencyCode.CNY, "TOP_UP", "snapshot-source-2"), "payment-adapter");

        Instant from = Instant.now().minusSeconds(60);
        Instant to = Instant.now().plusSeconds(60);
        var firstPage = reconciliationService.findJournalSnapshots(
                new AccountJournalSnapshotQuery(from, to, null, null, 1, null));

        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(firstPage.snapshotAt()).isNotNull();
        assertThat(firstPage.completeThrough()).isEqualTo(firstPage.snapshotAt());
        assertThat(firstPage.complete()).isFalse();
        assertThat(firstPage.nextCreatedAt()).isNotNull();
        assertThat(firstPage.nextJournalId()).isEqualTo(firstPage.items().getFirst().journalId());
        assertThat(firstPage.items().getFirst().lines()).hasSize(2);
        assertThat(firstPage.items().getFirst().status().name()).isEqualTo("POSTED");
        assertThat(firstPage.items().getFirst().lines().stream()
                .map(line -> line.debitAmount()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(firstPage.items().getFirst().amount());
        assertThat(firstPage.items().getFirst().lines().stream()
                .map(line -> line.creditAmount()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(firstPage.items().getFirst().amount());

        accountService.credit(new CreditFundsDTO("snapshot-credit-after-watermark", account.accountId(), "6.00",
                CurrencyCode.CNY, "TOP_UP", "snapshot-source-after-watermark"), "payment-adapter");
        jdbc.update("UPDATE account_journal SET created_at = ? WHERE operation_id = ?",
                java.sql.Timestamp.from(firstPage.snapshotAt().plusSeconds(2)), "snapshot-credit-after-watermark");

        var lastPage = reconciliationService.findJournalSnapshots(new AccountJournalSnapshotQuery(
                from, to, firstPage.nextCreatedAt(), firstPage.nextJournalId(), 1, firstPage.snapshotAt()));

        assertThat(lastPage.items()).hasSize(1);
        assertThat(lastPage.items().getFirst().operationId()).isNotEqualTo(firstPage.items().getFirst().operationId());
        assertThat(lastPage.hasMore()).isFalse();
        assertThat(lastPage.items()).noneMatch(item -> item.operationId().equals("snapshot-credit-after-watermark"));
        assertThat(lastPage.snapshotAt()).isEqualTo(firstPage.snapshotAt());
        assertThat(lastPage.completeThrough()).isEqualTo(firstPage.snapshotAt());
        assertThat(lastPage.complete()).isFalse();
        assertThat(lastPage.nextCreatedAt()).isNull();
        assertThat(lastPage.nextJournalId()).isNull();
    }

    @Test
    void rejectsInvalidJournalSnapshotRangeAndUnpairedCursor() {
        Instant from = Instant.parse("2026-12-02T00:00:00Z");
        Instant to = Instant.parse("2026-12-01T00:00:00Z");

        assertThatThrownBy(() -> reconciliationService.findJournalSnapshots(
                new AccountJournalSnapshotQuery(from, to, null, null, 100, null)))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> reconciliationService.findJournalSnapshots(
                new AccountJournalSnapshotQuery(from, from.plusSeconds(86400), from, null, 100, from)))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> reconciliationService.findJournalSnapshots(
                new AccountJournalSnapshotQuery(from, from.plusSeconds(32L * 86400), null, null, 100, null)))
                .isInstanceOf(BizException.class);
    }

    @Test
    void marksJournalSnapshotCompleteWhenWatermarkCoversTheRequestedRange() {
        Instant to = Instant.now().minusSeconds(1);
        Instant from = to.minusSeconds(30);

        var page = reconciliationService.findJournalSnapshots(new AccountJournalSnapshotQuery(
                from, to, null, null, 100, to));

        assertThat(page.items()).isEmpty();
        assertThat(page.hasMore()).isFalse();
        assertThat(page.snapshotAt()).isEqualTo(to);
        assertThat(page.completeThrough()).isEqualTo(to);
        assertThat(page.complete()).isTrue();
    }

    @Test
    void retriesOutboxFailuresWithStableEventIdsAndSanitizedErrors() {
        var account = createAccount();
        accountService.credit(new CreditFundsDTO("outbox-retry", account.accountId(), "3.00", CurrencyCode.CNY,
                "TOP_UP", "outbox-retry-source"), "payment-adapter");
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED' WHERE operation_id <> ?",
                "outbox-retry");
        String eventId = jdbc.queryForObject("SELECT event_id FROM account_outbox WHERE operation_id = ?",
                String.class, "outbox-retry");
        AccountOutboxRelay relay = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            throw new IllegalStateException("sensitive-card-token");
        }, 10, 3);

        relay.publishPending();

        assertThat(jdbc.queryForMap("SELECT delivery_status AS DELIVERY_STATUS, attempts AS ATTEMPTS, "
                + "last_error AS LAST_ERROR FROM account_outbox "
                + "WHERE event_id = ?", eventId))
                .containsEntry("DELIVERY_STATUS", "PENDING")
                .containsEntry("ATTEMPTS", 1)
                .containsEntry("LAST_ERROR", "IllegalStateException");
        assertThat(jdbc.queryForObject("SELECT last_error FROM account_outbox WHERE event_id = ?", String.class,
                eventId)).doesNotContain("sensitive-card-token");
        assertThat(jdbc.queryForObject("SELECT next_attempt_at <= TIMESTAMPADD(SECOND, 2, CURRENT_TIMESTAMP(6)) "
                + "FROM account_outbox WHERE event_id = ?", Boolean.class, eventId)).isTrue();

        AtomicReference<String> deliveredEventId = new AtomicReference<>();
        AccountOutboxRelay succeedingRelay = new AccountOutboxRelay(jdbc, transactionManager,
                event -> deliveredEventId.set(event.eventId()), 10, 3);
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMPADD(SECOND, 60, CURRENT_TIMESTAMP(6)) "
                + "WHERE event_id = ?", eventId);
        succeedingRelay.publishPending();
        assertThat(deliveredEventId.get()).isNull();

        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00' "
                + "WHERE event_id = ?", eventId);
        succeedingRelay.publishPending();

        assertThat(deliveredEventId.get()).isEqualTo(eventId);
        assertThat(jdbc.queryForMap("SELECT delivery_status AS DELIVERY_STATUS, attempts AS ATTEMPTS "
                + "FROM account_outbox WHERE event_id = ?", eventId))
                .containsEntry("DELIVERY_STATUS", "PUBLISHED")
                .containsEntry("ATTEMPTS", 2);
    }

    @Test
    void prioritizesOutboxEventsThatBecameDueFirst() {
        var account = createAccount();
        accountService.credit(new CreditFundsDTO("outbox-due-first", account.accountId(), "3.00", CurrencyCode.CNY,
                "TOP_UP", "outbox-due-first-source"), "payment-adapter");
        jdbc.update("UPDATE account_outbox SET occurred_at = TIMESTAMP '2000-01-01 00:00:00', "
                + "next_attempt_at = TIMESTAMP '2001-01-01 00:00:00' WHERE operation_id <> ?", "outbox-due-first");
        jdbc.update("UPDATE account_outbox SET occurred_at = TIMESTAMP '2001-01-01 00:00:00', "
                + "next_attempt_at = TIMESTAMP '2000-01-01 00:00:00' WHERE operation_id = ?", "outbox-due-first");
        AtomicReference<String> deliveredOperationId = new AtomicReference<>();
        AccountOutboxRelay relay = new AccountOutboxRelay(jdbc, transactionManager,
                event -> deliveredOperationId.set(event.operationId()), 1, 3);

        relay.publishPending();

        assertThat(deliveredOperationId.get()).isEqualTo("outbox-due-first");
    }

    @Test
    void preventsConcurrentRelaysFromPublishingTheSameActiveAttempt() throws Exception {
        createAccount();
        CountDownLatch enteredPublisher = new CountDownLatch(1);
        CountDownLatch releasePublisher = new CountDownLatch(1);
        AtomicInteger secondPublications = new AtomicInteger();
        AccountOutboxRelay first = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            enteredPublisher.countDown();
            if (!releasePublisher.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out");
        }, 10, 3);
        AccountOutboxRelay second = new AccountOutboxRelay(jdbc, transactionManager, event -> secondPublications.incrementAndGet(), 10, 3);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var firstResult = executor.submit(first::publishPending);
            try {
                assertThat(enteredPublisher.await(10, TimeUnit.SECONDS)).isTrue();
                second.publishPending();
                assertThat(secondPublications.get()).isZero();
            } finally {
                releasePublisher.countDown();
            }
            firstResult.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForMap("SELECT delivery_status AS DELIVERY_STATUS, attempts AS ATTEMPTS FROM account_outbox"))
                .containsEntry("DELIVERY_STATUS", "PUBLISHED")
                .containsEntry("ATTEMPTS", 1);
    }

    @Test
    void expiredOutboxAttemptCannotOverwriteANewerFailedAttempt() throws Exception {
        createAccount();
        CountDownLatch enteredPublisher = new CountDownLatch(1);
        CountDownLatch releasePublisher = new CountDownLatch(1);
        AccountOutboxRelay first = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            enteredPublisher.countDown();
            if (!releasePublisher.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out");
        }, 10, 3);
        AccountOutboxRelay second = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            throw new IllegalStateException("broker unavailable");
        }, 10, 3);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var firstResult = executor.submit(first::publishPending);
            try {
                assertThat(enteredPublisher.await(10, TimeUnit.SECONDS)).isTrue();
                jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00'");
                second.publishPending();
            } finally {
                releasePublisher.countDown();
            }
            firstResult.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForMap("SELECT delivery_status AS DELIVERY_STATUS, attempts AS ATTEMPTS, "
                + "last_error AS LAST_ERROR FROM account_outbox"))
                .containsEntry("DELIVERY_STATUS", "PENDING")
                .containsEntry("ATTEMPTS", 2)
                .containsEntry("LAST_ERROR", "IllegalStateException");
    }

    @Test
    void retriesAnAbandonedOutboxAttemptAfterItsClaimExpires() {
        createAccount();
        AccountOutboxRelay interrupted = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            throw new AssertionError("simulated process termination");
        }, 10, 3);
        assertThatThrownBy(interrupted::publishPending).isInstanceOf(AssertionError.class);

        AtomicInteger publications = new AtomicInteger();
        AccountOutboxRelay recovered = new AccountOutboxRelay(jdbc, transactionManager, event -> publications.incrementAndGet(), 10, 3);
        recovered.publishPending();
        assertThat(publications.get()).isZero();
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00'");
        recovered.publishPending();

        assertThat(publications.get()).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT delivery_status AS DELIVERY_STATUS, attempts AS ATTEMPTS FROM account_outbox"))
                .containsEntry("DELIVERY_STATUS", "PUBLISHED")
                .containsEntry("ATTEMPTS", 2);
    }

    @Test
    void retriesPublishedBatchWhenItsAcknowledgmentFails() {
        createAccount();
        accountService.createAccount(new CreateAccountDTO("batch-account-2", "campus-directory",
                "batch-subject-2", CurrencyCode.CNY), "card-admin");
        accountService.createAccount(new CreateAccountDTO("batch-account-3", "campus-directory",
                "batch-subject-3", CurrencyCode.CNY), "card-admin");
        JdbcTemplate failingJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... args) {
                if (sql.startsWith("UPDATE account_outbox SET delivery_status = 'PUBLISHED'")) {
                    throw new TransientDataAccessResourceException("injected acknowledgment failure");
                }
                return super.update(sql, args);
            }
        };
        java.util.List<String> firstDelivery = new java.util.ArrayList<>();
        AccountOutboxRelay failing = new AccountOutboxRelay(failingJdbc, transactionManager,
                event -> firstDelivery.add(event.eventId()), 10, 3);

        assertThatThrownBy(failing::publishPending).isInstanceOf(TransientDataAccessResourceException.class);
        assertThat(firstDelivery).hasSize(3).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE delivery_status = 'PENDING'",
                Integer.class)).isEqualTo(3);
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00'");
        java.util.List<String> retried = new java.util.ArrayList<>();
        new AccountOutboxRelay(jdbc, transactionManager, event -> retried.add(event.eventId()), 10, 3).publishPending();

        assertThat(retried).containsExactlyInAnyOrderElementsOf(firstDelivery);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE delivery_status = 'PUBLISHED' "
                + "AND attempts = 2", Integer.class)).isEqualTo(3);
    }

    @Test
    void preservesIndividualFailuresWhenAcknowledgingPublishedBatch() {
        createAccount();
        accountService.createAccount(new CreateAccountDTO("batch-mixed-2", "campus-directory",
                "batch-mixed-subject-2", CurrencyCode.CNY), "card-admin");
        accountService.createAccount(new CreateAccountDTO("batch-mixed-3", "campus-directory",
                "batch-mixed-subject-3", CurrencyCode.CNY), "card-admin");
        AccountOutboxRelay relay = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            if ("batch-mixed-2".equals(event.operationId())) throw new IllegalStateException("broker unavailable");
        }, 10, 3);

        relay.publishPending();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE delivery_status = 'PUBLISHED'",
                Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForMap("SELECT delivery_status AS DELIVERY_STATUS, attempts AS ATTEMPTS, "
                + "last_error AS LAST_ERROR FROM account_outbox WHERE operation_id = ?", "batch-mixed-2"))
                .containsEntry("DELIVERY_STATUS", "PENDING")
                .containsEntry("ATTEMPTS", 1)
                .containsEntry("LAST_ERROR", "IllegalStateException");
    }

    @Test
    void acknowledgesSuccessfulEventsBeforeContinuingAfterPublisherFailure() {
        accountService.createAccount(new CreateAccountDTO("batch-failure-1", "campus-directory",
                "batch-failure-subject-1", CurrencyCode.CNY), "card-admin");
        accountService.createAccount(new CreateAccountDTO("batch-failure-2", "campus-directory",
                "batch-failure-subject-2", CurrencyCode.CNY), "card-admin");
        accountService.createAccount(new CreateAccountDTO("batch-failure-3", "campus-directory",
                "batch-failure-subject-3", CurrencyCode.CNY), "card-admin");
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00' "
                + "WHERE operation_id = ?", "batch-failure-1");
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-02 00:00:00' "
                + "WHERE operation_id = ?", "batch-failure-2");
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-03 00:00:00' "
                + "WHERE operation_id = ?", "batch-failure-3");
        AccountOutboxRelay relay = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            if ("batch-failure-2".equals(event.operationId())) throw new IllegalStateException("broker unavailable");
            if ("batch-failure-3".equals(event.operationId())) throw new AssertionError("simulated termination");
        }, 10, 3);

        assertThatThrownBy(relay::publishPending).isInstanceOf(AssertionError.class);
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM account_outbox WHERE operation_id = ?",
                String.class, "batch-failure-1")).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM account_outbox WHERE operation_id = ?",
                String.class, "batch-failure-2")).isEqualTo("PENDING");
    }

    @Test
    void rollsBackTheWholeClaimBatchBeforePublishingWhenDatabaseFails() {
        createAccount();
        accountService.createAccount(new CreateAccountDTO("claim-rollback-2", "campus-directory",
                "claim-rollback-subject-2", CurrencyCode.CNY), "card-admin");
        JdbcTemplate failingJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... args) {
                int count = super.update(sql, args);
                if (sql.startsWith("UPDATE account_outbox SET attempts")) {
                    throw new TransientDataAccessResourceException("injected claim batch failure");
                }
                return count;
            }
        };
        AtomicInteger publications = new AtomicInteger();
        AccountOutboxRelay relay = new AccountOutboxRelay(failingJdbc, transactionManager, event -> publications.incrementAndGet(), 10, 3);

        assertThatThrownBy(relay::publishPending).isInstanceOf(TransientDataAccessResourceException.class);
        assertThat(publications.get()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE attempts = 0 "
                + "AND delivery_status = 'PENDING'", Integer.class)).isEqualTo(2);
    }

    @Test
    void rollsBackPartialClaimsBeforeRetryingOnlyEligibleEvents() {
        createAccount();
        accountService.createAccount(new CreateAccountDTO("claim-partial-2", "campus-directory",
                "claim-partial-subject-2", CurrencyCode.CNY), "card-admin");
        accountService.createAccount(new CreateAccountDTO("claim-partial-3", "campus-directory",
                "claim-partial-subject-3", CurrencyCode.CNY), "card-admin");
        AtomicInteger partialClaims = new AtomicInteger();
        JdbcTemplate competingJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public <T> java.util.List<T> query(String sql, org.springframework.jdbc.core.RowMapper<T> mapper,
                    Object... args) {
                java.util.List<T> result = super.query(sql, mapper, args);
                if (sql.startsWith("SELECT event_id, operation_id")) {
                    jdbc.update("UPDATE account_outbox SET attempts = 1, "
                            + "next_attempt_at = TIMESTAMPADD(SECOND, 60, CURRENT_TIMESTAMP(6)) "
                            + "WHERE operation_id = ?", "claim-partial-2");
                }
                return result;
            }

            @Override
            public int update(String sql, Object... args) {
                int count = super.update(sql, args);
                if (sql.startsWith("UPDATE account_outbox SET attempts = attempts + 1")) {
                    assertThat(count).isEqualTo(2);
                    partialClaims.incrementAndGet();
                }
                return count;
            }
        };
        AtomicInteger publications = new AtomicInteger();
        new AccountOutboxRelay(competingJdbc, transactionManager, event -> {
            assertThat(event.operationId()).isNotEqualTo("claim-partial-2");
            publications.incrementAndGet();
        }, 10, 3).publishPending();

        assertThat(partialClaims.get()).isEqualTo(1);
        assertThat(publications.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE attempts = 1 "
                + "AND delivery_status = 'PUBLISHED'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE attempts = 1 "
                + "AND delivery_status = 'PENDING'", Integer.class)).isEqualTo(1);
    }

    @Test
    void claimsUncontendedEventsWithinOneStatementPerTenEvents() {
        for (int i = 0; i < 21; i++) {
            accountService.createAccount(new CreateAccountDTO("claim-budget-" + i, "campus-directory",
                    "claim-budget-subject-" + i, CurrencyCode.CNY), "card-admin");
        }
        AtomicInteger claimStatements = new AtomicInteger();
        JdbcTemplate measuredJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int[] batchUpdate(String sql, java.util.List<? extends Object[]> args) {
                if (sql.startsWith("UPDATE account_outbox SET attempts")) claimStatements.addAndGet(args.size());
                return super.batchUpdate(sql, args);
            }

            @Override
            public int update(String sql, Object... args) {
                if (sql.startsWith("UPDATE account_outbox SET attempts")) claimStatements.incrementAndGet();
                return super.update(sql, args);
            }
        };
        AtomicInteger publications = new AtomicInteger();
        new AccountOutboxRelay(measuredJdbc, transactionManager, event -> publications.incrementAndGet(), 21, 3)
                .publishPending();

        assertThat(publications.get()).isEqualTo(21);
        assertThat(claimStatements.get()).isLessThanOrEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE attempts = 1 "
                + "AND delivery_status = 'PUBLISHED'", Integer.class)).isEqualTo(21);
    }

    @Test
    void recoversAllClaimedEventsWhenPublisherStopsDuringTheBatch() {
        createAccount();
        accountService.createAccount(new CreateAccountDTO("claim-crash-2", "campus-directory",
                "claim-crash-subject-2", CurrencyCode.CNY), "card-admin");
        accountService.createAccount(new CreateAccountDTO("claim-crash-3", "campus-directory",
                "claim-crash-subject-3", CurrencyCode.CNY), "card-admin");
        AccountOutboxRelay interrupted = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            throw new AssertionError("simulated termination");
        }, 10, 3);

        assertThatThrownBy(interrupted::publishPending).isInstanceOf(AssertionError.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE attempts = 1 "
                + "AND delivery_status = 'PENDING'", Integer.class)).isEqualTo(3);
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00'");
        java.util.Set<String> delivered = new java.util.HashSet<>();
        new AccountOutboxRelay(jdbc, transactionManager, event -> delivered.add(event.eventId()), 10, 3)
                .publishPending();

        assertThat(delivered).hasSize(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE attempts = 2 "
                + "AND delivery_status = 'PUBLISHED'", Integer.class)).isEqualTo(3);
    }

    @Test
    void concurrentRelaysClaimEachEventFromTheSameSnapshotOnlyOnce() throws Exception {
        for (int i = 0; i < 205; i++) {
            accountService.createAccount(new CreateAccountDTO("claim-race-" + i, "campus-directory",
                    "claim-race-subject-" + i, CurrencyCode.CNY), "card-admin");
        }
        CountDownLatch snapshots = new CountDownLatch(2);
        JdbcTemplate synchronizedJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public <T> java.util.List<T> query(String sql, org.springframework.jdbc.core.RowMapper<T> mapper,
                    Object... args) {
                java.util.List<T> result = super.query(sql, mapper, args);
                if (sql.startsWith("SELECT event_id, operation_id")) {
                    snapshots.countDown();
                    try {
                        if (!snapshots.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    }
                }
                return result;
            }
        };
        var deliveries = new java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>();
        AccountEventPublisher publisher = event -> deliveries.computeIfAbsent(event.eventId(),
                ignored -> new AtomicInteger()).incrementAndGet();
        AccountOutboxRelay first = new AccountOutboxRelay(synchronizedJdbc, transactionManager, publisher, 205, 3);
        AccountOutboxRelay second = new AccountOutboxRelay(synchronizedJdbc, transactionManager, publisher, 205, 3);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstResult = executor.submit(first::publishPending);
            var secondResult = executor.submit(second::publishPending);
            firstResult.get(30, TimeUnit.SECONDS);
            secondResult.get(30, TimeUnit.SECONDS);
        }
        assertThat(deliveries).hasSize(205);
        assertThat(deliveries.values()).allSatisfy(count -> assertThat(count.get()).isEqualTo(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE attempts = 1 "
                + "AND delivery_status = 'PUBLISHED'", Integer.class)).isEqualTo(205);
    }

    @Test
    void movesRepeatedOutboxFailuresToManualReview() {
        var account = createAccount();
        accountService.credit(new CreditFundsDTO("outbox-review", account.accountId(), "3.00", CurrencyCode.CNY,
                "TOP_UP", "outbox-review-source"), "payment-adapter");
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED' WHERE operation_id <> ?",
                "outbox-review");
        String eventId = jdbc.queryForObject("SELECT event_id FROM account_outbox WHERE operation_id = ?",
                String.class, "outbox-review");
        AccountOutboxRelay failingRelay = new AccountOutboxRelay(jdbc, transactionManager, event -> {
            throw new IllegalStateException("broker unavailable");
        }, 10, 2);

        failingRelay.publishPending();
        jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00' "
                + "WHERE event_id = ?", eventId);
        failingRelay.publishPending();

        assertThat(jdbc.queryForMap("SELECT delivery_status AS DELIVERY_STATUS, attempts AS ATTEMPTS, "
                + "last_error AS LAST_ERROR FROM account_outbox "
                + "WHERE event_id = ?", eventId))
                .containsEntry("DELIVERY_STATUS", "MANUAL_REVIEW")
                .containsEntry("ATTEMPTS", 2)
                .containsEntry("LAST_ERROR", "IllegalStateException");
    }

    @Test
    void bindsLifecycleIdempotencyToThePathResource() {
        var firstAccount = createAccount();
        var secondAccount = createAccount();
        var request = new ChangeAccountStatusDTO("shared-status-operation", AccountStatus.FROZEN, "Review");

        accountService.changeAccountStatus(firstAccount.accountId(), request, "card-admin");
        assertThatThrownBy(() -> accountService.changeAccountStatus(secondAccount.accountId(), request, "card-admin"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode().value())
                        .isEqualTo(409));
        assertThat(accountService.getAccount(secondAccount.accountId()).status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void bindsOperationIdempotencyToTheAuthorizedCaller() {
        var account = createAccount();
        var credit = new CreditFundsDTO("caller-bound-credit", account.accountId(), "2.00", CurrencyCode.CNY,
                "TOP_UP", "caller-bound-source");
        accountService.credit(credit, "payment-adapter");

        assertThatThrownBy(() -> accountService.credit(credit, "clearing"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode().value())
                        .isEqualTo(409));
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("2.00");
    }

    @Test
    void debitCommandPersistsRejectionAcrossBalanceChangesAndRetries() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        var debit = new DebitFundsDTO("command-insufficient", account.accountId(), card.cardId(), "5.00",
                CurrencyCode.CNY, "SALE", "command-insufficient-source");

        var rejected = accountService.debitCommand(debit, "transaction");
        assertThat(rejected.status().name()).isEqualTo("REJECTED");
        assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(accountService.getDebitCommand(debit.operationId())).isEqualTo(rejected);
        accountService.credit(new CreditFundsDTO("command-top-up", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "command-top-up-source"), "payment-adapter");
        assertThat(accountService.debitCommand(debit, "transaction")).isEqualTo(rejected);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("10.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, debit.operationId())).isZero();
        assertThatThrownBy(() -> accountService.debitCommand(new DebitFundsDTO(debit.operationId(),
                debit.accountId(), debit.cardId(), "6.00", debit.currency(), debit.sourceType(), debit.sourceRef()),
                "transaction")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void debitCommandPostsOnceAndIsQueryableAfterLostResponse() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("command-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "command-credit-source"), "payment-adapter");
        var debit = new DebitFundsDTO("command-posted", account.accountId(), card.cardId(), "5.00",
                CurrencyCode.CNY, "SALE", "command-posted-source");
        var posted = accountService.debitCommand(debit, "transaction");
        assertThat(posted.status().name()).isEqualTo("POSTED");
        assertThat(posted.journalId()).isNotNull();
        assertThat(accountService.getDebitCommand(debit.operationId())).isEqualTo(posted);
        assertThat(accountService.debitCommand(debit, "transaction")).isEqualTo(posted);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("5.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, debit.operationId())).isEqualTo(1);
        assertThat(accountService.getOperation(debit.operationId()).operationType().name()).isEqualTo("DEBIT");
        accountService.reverse(reverse("command-reverse", account.accountId(), debit.operationId(), "5.00",
                "command-reverse-source"), "transaction");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("10.00");
    }

    @Test
    void concurrentIdenticalDebitCommandsProduceOneJournal() throws Exception {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("command-race-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "command-race-credit-source"), "payment-adapter");
        var debit = new DebitFundsDTO("command-race", account.accountId(), card.cardId(), "5.00",
                CurrencyCode.CNY, "SALE", "command-race-source");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { ready.countDown(); start.await(); return accountService.debitCommand(debit, "transaction"); });
            var second = executor.submit(() -> { ready.countDown(); start.await(); return accountService.debitCommand(debit, "transaction"); });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(second.get(20, TimeUnit.SECONDS));
        }
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("5.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, debit.operationId())).isEqualTo(1);
    }

    @Test
    void debitCommandForMissingAccountIsNotFoundAndLeavesNoOperation() {
        var debit = new DebitFundsDTO("command-missing-account", UUID.randomUUID(), UUID.randomUUID(), "1.00",
                CurrencyCode.CNY, "SALE", "command-missing-source");
        assertThatThrownBy(() -> accountService.debitCommand(debit, "transaction"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode().value()).isEqualTo(404));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_operation WHERE operation_id = ?",
                Integer.class, debit.operationId())).isZero();
    }

    @Test
    void allowsFrozenAccountsToReceiveCreditsButRejectsNewDebits() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.changeAccountStatus(account.accountId(), new ChangeAccountStatusDTO(
                "freeze-account", AccountStatus.FROZEN, "Account review"), "card-admin");

        accountService.credit(new CreditFundsDTO("frozen-credit", account.accountId(), "5.00", CurrencyCode.CNY,
                "TOP_UP", "frozen-credit-source"), "payment-adapter");
        assertThatThrownBy(() -> accountService.debit(new DebitFundsDTO(
                "frozen-debit", account.accountId(), card.cardId(), "1.00", CurrencyCode.CNY,
                "SALE", "frozen-debit-source"), "transaction"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("5.00");
    }

    @Test
    void rejectsDebitForAnotherAccountsCardOrAnUnboundCardWithoutSideEffects() {
        var account = createAccount();
        var otherAccount = createAccount();
        var otherCard = registerAndBind(otherAccount.accountId());
        accountService.credit(new CreditFundsDTO("credit-binding-check", account.accountId(), "5.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-binding-check"), "payment-adapter");

        assertThatThrownBy(() -> accountService.debit(new DebitFundsDTO("debit-wrong-card", account.accountId(),
                otherCard.cardId(), "1.00", CurrencyCode.CNY, "SALE", "sale-wrong-card"), "transaction"))
                .isInstanceOf(ResponseStatusException.class);
        accountService.unbindCard(otherAccount.accountId(), otherCard.cardId(), "unbind-check", "Card replacement",
                "card-admin");
        assertThatThrownBy(() -> accountService.debit(new DebitFundsDTO("debit-unbound-card", account.accountId(),
                otherCard.cardId(), "1.00", CurrencyCode.CNY, "SALE", "sale-unbound-card"), "transaction"))
                .isInstanceOf(ResponseStatusException.class);

        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("5.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_operation WHERE operation_id IN (?, ?)",
                Integer.class, "debit-wrong-card", "debit-unbound-card")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id IN (?, ?)",
                Integer.class, "debit-wrong-card", "debit-unbound-card")).isZero();
    }

    @Test
    void serializesConcurrentDebitsAndNeverAllowsAnOverdraft() throws Exception {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-2", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "top-up-2"), "payment-adapter");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> attemptDebit(account.accountId(), card.cardId(), "debit-1",
                    "sale-1", ready, start));
            var second = executor.submit(() -> attemptDebit(account.accountId(), card.cardId(), "debit-2",
                    "sale-2", ready, start));
            ready.await();
            start.countDown();

            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder("POSTED", "CONFLICT");
        }

        assertThat(jdbc.queryForObject(
                "SELECT available_balance FROM account_balance WHERE account_id = ?",
                BigDecimal.class, account.accountId().toString())).isEqualByComparingTo("3.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal", Integer.class)).isEqualTo(2);
    }

    @Test
    void allowsConcurrentDebitsAgainstDifferentAccounts() throws Exception {
        var firstAccount = createAccount();
        var secondAccount = createAccount();
        var firstCard = registerAndBind(firstAccount.accountId());
        var secondCard = registerAndBind(secondAccount.accountId());
        accountService.credit(new CreditFundsDTO("credit-independent-1", firstAccount.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-independent-1"), "payment-adapter");
        accountService.credit(new CreditFundsDTO("credit-independent-2", secondAccount.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-independent-2"), "payment-adapter");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> attemptDebit(firstAccount.accountId(), firstCard.cardId(),
                    "debit-independent-1", "sale-independent-1", ready, start));
            var second = executor.submit(() -> attemptDebit(secondAccount.accountId(), secondCard.cardId(),
                    "debit-independent-2", "sale-independent-2", ready, start));
            ready.await();
            start.countDown();

            assertThat(java.util.List.of(first.get(), second.get())).containsOnly("POSTED");
        }

        assertThat(accountService.getBalance(firstAccount.accountId()).availableBalance()).isEqualTo("3.00");
        assertThat(accountService.getBalance(secondAccount.accountId()).availableBalance()).isEqualTo("3.00");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ONECARD_ACCOUNT_CRASH_IT_ENABLED", matches = "true")
    void recoversReservationAfterProcessCrashesBeforeCommit() throws Exception {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-reserve-crash", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-reserve-crash"), "payment-adapter");
        Instant expiry = Instant.now().plusSeconds(3600);
        var request = new CreateReservationDTO("reserve-crash", account.accountId(), card.cardId(),
                "terminal-crash", "7.00", CurrencyCode.CNY, 1L, expiry);
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Process worker = new ProcessBuilder(javaExecutable, "-cp", classpath, AccountReservationCrashWorker.class.getName(),
                request.operationId(), account.accountId().toString(), card.cardId().toString(), expiry.toString())
                .redirectErrorStream(true).start();
        boolean exited = worker.waitFor(60, TimeUnit.SECONDS);
        if (!exited) worker.destroyForcibly().waitFor();
        String output = new String(worker.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(exited).as("crash worker completed: %s", output).isTrue();
        assertThat(worker.exitValue()).as("crash worker reached the pre-commit point: %s", output).isEqualTo(77);

        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("10.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("0.00");
        for (String table : new String[] {"account_operation", "account_reservation", "account_journal",
                "account_audit", "account_outbox"}) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE operation_id = ?",
                    Integer.class, request.operationId())).as(table).isZero();
        }
        var reservation = accountService.createReservation(request, "transaction");
        assertThat(accountService.createReservation(request, "transaction")).isEqualTo(reservation);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("3.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("7.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ONECARD_ACCOUNT_CRASH_IT_ENABLED", matches = "true")
    void recoversReservationAfterProcessCrashesAfterCommit() throws Exception {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-reserve-post-commit", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-reserve-post-commit"), "payment-adapter");
        Instant expiry = Instant.now().plusSeconds(3600);
        var request = new CreateReservationDTO("reserve-post-commit", account.accountId(), card.cardId(),
                "terminal-crash", "7.00", CurrencyCode.CNY, 1L, expiry);
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Process worker = new ProcessBuilder(javaExecutable, "-cp", classpath, AccountReservationCrashWorker.class.getName(),
                request.operationId(), account.accountId().toString(), card.cardId().toString(), expiry.toString(),
                "after-commit").redirectErrorStream(true).start();
        boolean exited = worker.waitFor(60, TimeUnit.SECONDS);
        if (!exited) worker.destroyForcibly().waitFor();
        String output = new String(worker.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(exited).as("crash worker completed: %s", output).isTrue();
        assertThat(worker.exitValue()).as("crash worker reached the post-commit point: %s", output).isEqualTo(78);

        var reservation = accountService.createReservation(request, "transaction");
        assertThat(accountService.createReservation(request, "transaction")).isEqualTo(reservation);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("3.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("7.00");
        for (String table : new String[] {"account_operation", "account_reservation", "account_journal",
                "account_audit", "account_outbox"}) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE operation_id = ?",
                    Integer.class, request.operationId())).as(table).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal_line WHERE journal_id = "
                        + "(SELECT journal_id FROM account_journal WHERE operation_id = ?)",
                Integer.class, request.operationId())).isEqualTo(2);
        assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
        assertThat(reconciliationService.reconcile().unbalancedJournalIds()).isEmpty();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ONECARD_ACCOUNT_NETWORK_FAULT_IT_ENABLED", matches = "true")
    void rollsBackAndRetriesWhenDatabaseConnectionDropsDuringPosting() throws Exception {
        var account = createAccount();
        var request = new CreditFundsDTO("credit-connection-drop", account.accountId(), "4.00", CurrencyCode.CNY,
                "TOP_UP", "top-up-connection-drop");
        var target = java.net.URI.create(DATABASE_URL.substring("jdbc:".length()));
        try (var proxy = new DatabaseConnectionDropProxy(target.getHost(), target.getPort());
                var dataSource = new HikariDataSource()) {
            dataSource.setJdbcUrl("jdbc:mysql://127.0.0.1:" + proxy.port() + target.getRawPath() + "?socketTimeout=5000");
            dataSource.setUsername(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_USERNAME"));
            dataSource.setPassword(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_PASSWORD"));
            dataSource.setMaximumPoolSize(1);
            dataSource.setConnectionTimeout(5000);
            var failingJdbc = new JdbcTemplate(dataSource) {
                private boolean dropped;

                @Override
                public int update(String sql, Object... parameters) {
                    if (!dropped && sql.startsWith("INSERT INTO account_outbox")) {
                        dropped = true;
                        proxy.dropConnections();
                    }
                    return super.update(sql, parameters);
                }
            };
            var service = new AccountDomainService(failingJdbc, new AccountReviewHoldMapper(failingJdbc),
                    new DataSourceTransactionManager(dataSource), objectMapper);
            assertThatThrownBy(() -> service.credit(request, "payment-adapter")).isInstanceOf(RuntimeException.class);
            assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("0.00");
            for (String table : new String[] {"account_operation", "account_journal", "account_audit", "account_outbox"}) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE operation_id = ?",
                        Integer.class, request.operationId())).as(table).isZero();
            }
            var result = service.credit(request, "payment-adapter");
            assertThat(service.credit(request, "payment-adapter")).isEqualTo(result);
            assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("4.00");
            for (String table : new String[] {"account_operation", "account_journal", "account_audit", "account_outbox"}) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE operation_id = ?",
                        Integer.class, request.operationId())).as(table).isEqualTo(1);
            }
            assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
            assertThat(reconciliationService.reconcile().unbalancedJournalIds()).isEmpty();
        }
    }

    @Test
    void rollsBackReservationWhenOutboxWriteFailsAndRetriesWithTheSameOperation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-reserve-rollback", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-reserve-rollback"), "payment-adapter");
        var request = new CreateReservationDTO("reserve-rollback", account.accountId(), card.cardId(),
                "terminal-rollback", "7.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600));
        JdbcTemplate failingJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... args) {
                if (sql.startsWith("INSERT INTO account_outbox")) {
                    throw new TransientDataAccessResourceException("injected outbox write failure");
                }
                return super.update(sql, args);
            }
        };
        var failingService = new AccountDomainService(failingJdbc, new AccountReviewHoldMapper(failingJdbc), transactionManager, objectMapper);

        assertThatThrownBy(() -> failingService.createReservation(request, "transaction"))
                .isInstanceOf(TransientDataAccessResourceException.class);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("10.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("0.00");
        for (String table : new String[] {"account_operation", "account_reservation", "account_journal",
                "account_audit", "account_outbox"}) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE operation_id = ?",
                    Integer.class, request.operationId())).as(table).isZero();
        }

        var reservation = accountService.createReservation(request, "transaction");
        assertThat(reservation.remainingAmount()).isEqualTo("7.00");
        assertThat(accountService.createReservation(request, "transaction")).isEqualTo(reservation);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("3.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("7.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
    }

    @Test
    void rollsBackFailedReservationReleaseAndRetriesWithTheSameOperation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-release-rollback", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-release-rollback"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("reserve-release-rollback",
                account.accountId(), card.cardId(), "terminal-release-rollback", "7.00", CurrencyCode.CNY,
                1L, Instant.now().plusSeconds(3600)), "transaction");
        var request = new ReleaseReservationDTO("release-rollback", "2.00", "Compensation");
        JdbcTemplate failingJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... args) {
                if (sql.startsWith("INSERT INTO account_outbox")) {
                    throw new TransientDataAccessResourceException("injected outbox write failure");
                }
                return super.update(sql, args);
            }
        };
        var failingService = new AccountDomainService(failingJdbc, new AccountReviewHoldMapper(failingJdbc), transactionManager, objectMapper);

        assertThatThrownBy(() -> failingService.releaseReservation(reservation.reservationId(), request, "transaction"))
                .isInstanceOf(TransientDataAccessResourceException.class);
        assertThat(accountService.getReservation(reservation.reservationId()).remainingAmount()).isEqualTo("7.00");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("3.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("7.00");
        for (String table : new String[] {"account_operation", "account_journal", "account_audit", "account_outbox"}) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE operation_id = ?",
                    Integer.class, request.operationId())).as(table).isZero();
        }

        var released = accountService.releaseReservation(reservation.reservationId(), request, "transaction");
        assertThat(accountService.releaseReservation(reservation.reservationId(), request, "transaction"))
                .isEqualTo(released);
        assertThat(released.remainingAmount()).isEqualTo("5.00");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("5.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("5.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
    }

    @Test
    void serializesConcurrentReservationsAcrossCardsAndDevices() throws Exception {
        var account = createAccount();
        var firstCard = registerAndBind(account.accountId());
        var secondCard = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-reserve-race", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-reserve-race"), "payment-adapter");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> attemptReservation(account.accountId(), firstCard.cardId(),
                    "reserve-race-1", "terminal-1", ready, start));
            var second = executor.submit(() -> attemptReservation(account.accountId(), secondCard.cardId(),
                    "reserve-race-2", "terminal-2", ready, start));
            ready.await();
            start.countDown();

            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder("POSTED", "CONFLICT");
        }

        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("3.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("7.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_reservation WHERE account_id = ?",
                Integer.class, account.accountId().toString())).isEqualTo(1);
    }

    @Test
    void serializesConcurrentPartialSettlementsAgainstOneReservation() throws Exception {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-settle-race", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "top-up-settle-race"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("reserve-settle-race",
                account.accountId(), card.cardId(), "terminal-settle-race", "8.00", CurrencyCode.CNY, 1L,
                Instant.now().plusSeconds(3600)), "transaction");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> attemptSettlement(reservation.reservationId(), "settle-race-1",
                    "offline-race-1", ready, start));
            var second = executor.submit(() -> attemptSettlement(reservation.reservationId(), "settle-race-2",
                    "offline-race-2", ready, start));
            ready.await();
            start.countDown();

            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder("POSTED", "CONFLICT");
        }

        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("5.00");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("2.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("3.00");
        assertThat(accountService.getReservation(reservation.reservationId()).remainingAmount()).isEqualTo("3.00");
    }

    @Test
    void reconciliationFindsBalanceProjectionAndJournalDiscrepancies() {
        var account = createAccount();
        accountService.credit(new CreditFundsDTO("credit-reconcile", account.accountId(), "5.00", CurrencyCode.CNY,
                "TOP_UP", "top-up-reconcile"), "payment-adapter");

        var balanced = reconciliationService.reconcile();
        assertThat(balanced.accountCount()).isEqualTo(1);
        assertThat(balanced.accountMismatches()).isEmpty();
        assertThat(balanced.unbalancedJournalIds()).isEmpty();

        jdbc.update("UPDATE account_balance SET book_balance = book_balance + 0.01, "
                        + "available_balance = available_balance + 0.01 WHERE account_id = ?",
                account.accountId().toString());
        jdbc.update("UPDATE account_journal_line SET credit_amount = credit_amount + 0.02 "
                        + "WHERE line_no = 2 AND journal_id = "
                        + "(SELECT journal_id FROM account_journal WHERE operation_id = ?)",
                "credit-reconcile");
        UUID journalId = accountService.getOperation("credit-reconcile").journalId();
        assertThat(jdbc.queryForObject("SELECT SUM(credit_amount) - SUM(debit_amount) "
                        + "FROM account_journal_line WHERE journal_id = ?", BigDecimal.class, journalId.toString()))
                .isEqualByComparingTo("0.02");

        var mismatched = reconciliationService.reconcile();
        assertThat(mismatched.accountMismatches()).singleElement()
                .satisfies(mismatch -> assertThat(mismatch.accountId()).isEqualTo(account.accountId()));
        assertThat(mismatched.unbalancedJournalIds()).containsExactly(journalId);
    }

    @Test
    void permitsPartialRefundsUpToOriginalAmountAndUsesSuspenseAfterClosure() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-3", account.accountId(), "8.00", CurrencyCode.CNY,
                "TOP_UP", "top-up-3"), "payment-adapter");
        AccountOperationVO original = accountService.debit(new DebitFundsDTO(
                "debit-3", account.accountId(), card.cardId(), "6.00", CurrencyCode.CNY, "SALE", "sale-3"),
                "transaction");

        accountService.reverse(reverse("reverse-3a", account.accountId(), original.operationId(), "2.00", "refund-3a"),
                "payment-adapter");
        accountService.reverse(reverse("reverse-3b", account.accountId(), original.operationId(), "2.00", "refund-3b"),
                "payment-adapter");
        assertThatThrownBy(() -> accountService.reverse(
                reverse("reverse-3c", account.accountId(), original.operationId(), "2.01", "refund-3c"),
                "payment-adapter"))
                .isInstanceOf(ResponseStatusException.class);

        accountService.debit(new DebitFundsDTO(
                "debit-3b", account.accountId(), card.cardId(), "6.00", CurrencyCode.CNY, "SALE", "sale-3b"),
                "transaction");
        accountService.unbindCard(account.accountId(), card.cardId(), "unbind-3", "Card replacement", "card-admin");
        accountService.changeAccountStatus(account.accountId(),
                new ChangeAccountStatusDTO("close-3", AccountStatus.CLOSED, "Account closure"), "card-admin");
        accountService.reverse(reverse("reverse-3d", account.accountId(), original.operationId(), "2.00", "refund-3d"),
                "payment-adapter");

        assertThat(jdbc.queryForObject(
                "SELECT SUM(l.credit_amount) FROM account_journal_line l "
                        + "JOIN account_journal j ON j.journal_id = l.journal_id "
                        + "JOIN ledger_account a ON a.ledger_account_id = l.ledger_account_id "
                        + "WHERE j.operation_id = ? AND a.control_key = 'REFUND_SUSPENSE'",
                BigDecimal.class, "reverse-3d")).isEqualByComparingTo("2.00");
        assertThat(jdbc.queryForObject(
                "SELECT book_balance FROM account_balance WHERE account_id = ?",
                BigDecimal.class, account.accountId().toString())).isEqualByComparingTo("0.00");
    }

    @Test
    void reversesPostedTopUpCreditsIdempotentlyWithoutExceedingOriginalAmount() {
        var account = createAccount();
        AccountOperationVO original = accountService.credit(new CreditFundsDTO("credit-reversal-original",
                account.accountId(), "10.00", CurrencyCode.CNY, "PAYMENT", "channel-payment-1"), "payment-adapter");
        ReverseCreditFundsDTO firstRequest = reverseCredit("credit-reversal-1", account.accountId(),
                original.operationId(), "3.00", "channel-refund-1");

        AccountOperationVO first = accountService.reverseCredit(firstRequest, "payment-adapter");
        AccountOperationVO retry = accountService.reverseCredit(firstRequest, "payment-adapter");

        assertThat(first.operationType()).isEqualTo(com.onecard.account.api.dto.AccountOperationType.CREDIT_REVERSAL);
        assertThat(retry.journalId()).isEqualTo(first.journalId());
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("7.00");
        assertThatThrownBy(() -> accountService.reverseCredit(reverseCredit("credit-reversal-overrun",
                account.accountId(), original.operationId(), "7.01", "channel-refund-2"), "payment-adapter"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(jdbc.queryForObject("SELECT SUM(l.debit_amount) - SUM(l.credit_amount) "
                        + "FROM account_journal_line l JOIN account_journal j ON j.journal_id = l.journal_id "
                        + "WHERE j.operation_id = ?", BigDecimal.class, first.operationId()))
                .isEqualByComparingTo("0.00");
        assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
        assertThat(reconciliationService.reconcile().unbalancedJournalIds()).isEmpty();
    }

    @Test
    void refusesCreditReversalWhenFundsAreNoLongerAvailable() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        AccountOperationVO original = accountService.credit(new CreditFundsDTO("credit-reversal-spent-original",
                account.accountId(), "10.00", CurrencyCode.CNY, "PAYMENT", "channel-payment-2"), "payment-adapter");
        accountService.debit(new DebitFundsDTO("credit-reversal-spend", account.accountId(), card.cardId(), "8.00",
                CurrencyCode.CNY, "SALE", "sale-credit-reversal"), "transaction");

        assertThatThrownBy(() -> accountService.reverseCredit(reverseCredit("credit-reversal-insufficient",
                account.accountId(), original.operationId(), "3.00", "channel-refund-3"), "payment-adapter"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("2.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, "credit-reversal-insufficient")).isZero();
    }

    @Test
    void approvedOfflineReviewPostsExactlyOnceAndPreservesOtherHolds() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("approve-review-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "approve-review-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("approve-review-reserve", account.accountId(),
                card.cardId(), "terminal-1", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("approve-review-hold-1",
                "approve-review-source-1", ReservationDecision.NEED_REVIEW, "2.00", "Review"), "device");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("approve-review-hold-2",
                "approve-review-source-2", ReservationDecision.NEED_REVIEW, "1.00", "Review"), "device");
        var review = new ReviewHoldDTO("approve-review-op", "approve-review-hold-1", ReviewHoldDTO.Decision.APPROVE, "Verified");
        var first = accountService.reviewHold(review, "reviewer-1");
        assertThat(accountService.reviewHold(review, "reviewer-1")).isEqualTo(first);
        assertThat(first.status()).isEqualTo(ReservationStatus.NEED_REVIEW);
        assertThat(first.remainingAmount()).isEqualTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("4.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, review.operationId())).isEqualTo(1);
        String payload = jdbc.queryForObject("SELECT payload FROM account_outbox WHERE operation_id = ?",
                String.class, review.operationId());
        assertThat(payload).contains("approve-review-hold-1", reservation.reservationId().toString(), "APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE operation_id = ?",
                Integer.class, review.operationId())).isEqualTo(1);
        assertThatThrownBy(() -> accountService.reviewHold(new ReviewHoldDTO("approve-review-op-2", review.holdOperationId(),
                ReviewHoldDTO.Decision.APPROVE, "Repeated"), "reviewer-1")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void approvingFinalReviewSettlesTheEntireReservation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("final-review-credit", account.accountId(), "5.00", CurrencyCode.CNY,
                "TOP_UP", "final-review-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("final-review-reserve", account.accountId(),
                card.cardId(), "terminal-1", "5.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("final-review-hold",
                "final-review-source", ReservationDecision.NEED_REVIEW, "5.00", "Review"), "device");
        var result = accountService.reviewHold(new ReviewHoldDTO("final-review-op", "final-review-hold",
                ReviewHoldDTO.Decision.APPROVE, "Verified"), "reviewer-1");
        assertThat(result.status()).isEqualTo(ReservationStatus.SETTLED);
        assertThat(result.remainingAmount()).isEqualTo("0.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("0.00");
        assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
        assertThat(reconciliationService.reconcile().unbalancedJournalIds()).isEmpty();
    }

    @Test
    void rejectedOfflineReviewKeepsFundsReservedForCompensation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("reject-review-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "reject-review-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("reject-review-reserve", account.accountId(),
                card.cardId(), "terminal-1", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("reject-review-hold",
                "reject-review-source", ReservationDecision.NEED_REVIEW, "2.00", "Review"), "device");
        var review = new ReviewHoldDTO("reject-review-op", "reject-review-hold", ReviewHoldDTO.Decision.REJECT, "Investigate");
        assertThat(accountService.reviewHold(review, "reviewer-1").status()).isEqualTo(ReservationStatus.NEED_REVIEW);
        assertThat(accountService.reviewHold(review, "reviewer-1").status()).isEqualTo(ReservationStatus.NEED_REVIEW);
        assertThat(jdbc.queryForObject("SELECT review_status FROM account_review_hold WHERE operation_id = ?",
                String.class, "reject-review-hold")).isEqualTo("COMPENSATING");
        assertThat(jdbc.queryForObject("SELECT payload FROM account_outbox WHERE operation_id = ?",
                String.class, review.operationId())).contains("reject-review-hold", "COMPENSATING");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
        assertThatThrownBy(() -> accountService.releaseReservation(reservation.reservationId(),
                new ReleaseReservationDTO("reject-review-release", "2.00", "Unresolved"), "transaction"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void concurrentApprovalCommandsCannotPostTheSameReviewTwice() throws Exception {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("review-race-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "review-race-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("review-race-reserve", account.accountId(),
                card.cardId(), "terminal-1", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("review-race-hold",
                "review-race-source", ReservationDecision.NEED_REVIEW, "2.00", "Review"), "device");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> attemptReviewDecision("review-race-op-1", ready, start));
            var second = executor.submit(() -> attemptReviewDecision("review-race-op-2", ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(java.util.List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("POSTED", "CONFLICT");
        }
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("4.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id IN (?, ?)",
                Integer.class, "review-race-op-1", "review-race-op-2")).isEqualTo(1);
    }

    @Test
    void reviewApprovalRollsBackJournalAndHoldWhenOutboxFails() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("review-rollback-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "review-rollback-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("review-rollback-reserve", account.accountId(),
                card.cardId(), "terminal-1", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("review-rollback-hold",
                "review-rollback-source", ReservationDecision.NEED_REVIEW, "2.00", "Review"), "device");
        JdbcTemplate failingJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... parameters) {
                if (sql.startsWith("INSERT INTO account_outbox")) throw new TransientDataAccessResourceException("injected failure");
                return super.update(sql, parameters);
            }
        };
        var failingService = new AccountDomainService(failingJdbc, new AccountReviewHoldMapper(failingJdbc), transactionManager, objectMapper);
        var request = new ReviewHoldDTO("review-rollback-op", "review-rollback-hold", ReviewHoldDTO.Decision.APPROVE, "Verified");
        assertThatThrownBy(() -> failingService.reviewHold(request, "reviewer-1"))
                .isInstanceOf(TransientDataAccessResourceException.class);
        assertThat(jdbc.queryForObject("SELECT review_status FROM account_review_hold WHERE operation_id = ?",
                String.class, "review-rollback-hold")).isEqualTo("PENDING");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, request.operationId())).isZero();
        assertThat(accountService.reviewHold(request, "reviewer-1").remainingAmount()).isEqualTo("4.00");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ONECARD_REVIEW_DB_FAULT_ENABLED", matches = "true")
    void reviewRecoversAfterDatabaseStopsBeforeCommit() throws Exception {
        Path coordination = Path.of(System.getenv("ONECARD_REVIEW_DB_FAULT_DIR"));
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("fault-review-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "fault-review-source"), "fixture");
        var reservation = accountService.createReservation(new CreateReservationDTO("fault-review-reserve", account.accountId(),
                card.cardId(), "terminal-fault", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "fixture");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("fault-review-hold",
                "fault-review-hold", ReservationDecision.NEED_REVIEW, "2.00", "Review"), "fixture");
        JdbcTemplate interruptedJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... parameters) {
                int result = super.update(sql, parameters);
                if (sql.startsWith("INSERT INTO account_outbox")) {
                    try {
                        java.nio.file.Files.createFile(coordination.resolve("before-commit"));
                        awaitFaultMarker(coordination.resolve("database-stopped"));
                    } catch (Exception exception) {
                        throw new IllegalStateException("Fault coordination failed", exception);
                    }
                }
                return result;
            }
        };
        var interrupted = new AccountDomainService(interruptedJdbc, new AccountReviewHoldMapper(interruptedJdbc),
                transactionManager, objectMapper);
        var request = new ReviewHoldDTO("fault-review-decision", "fault-review-hold", ReviewHoldDTO.Decision.APPROVE, "Verified");
        assertThatThrownBy(() -> interrupted.reviewHold(request, "reviewer-1")).isInstanceOf(RuntimeException.class);
        java.nio.file.Files.createFile(coordination.resolve("commit-failed"));
        awaitFaultMarker(coordination.resolve("database-ready"));
        assertThat(accountService.reviewHold(request, "reviewer-1").remainingAmount()).isEqualTo("4.00");
        assertThat(accountService.reviewHold(request, "reviewer-1").remainingAmount()).isEqualTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("4.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE operation_id = ?",
                Integer.class, request.operationId())).isEqualTo(1);
        assertThat(reconciliationService.reconcile().unbalancedJournalIds()).isEmpty();
        assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
    }

    private static void awaitFaultMarker(Path path) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(15);
        while (!java.nio.file.Files.exists(path) && System.nanoTime() < deadline) Thread.sleep(100);
        if (!java.nio.file.Files.exists(path)) throw new IllegalStateException("Database fault coordination timed out");
    }

    @Test
    void compensationNeedsARejectionAndReleasesOnlyTheDocumentedHoldOnce() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("comp-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "comp-credit"), "fixture");
        var reservation = accountService.createReservation(new CreateReservationDTO("comp-reserve", account.accountId(),
                card.cardId(), "terminal-comp", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "fixture");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("comp-hold", "comp-hold",
                ReservationDecision.NEED_REVIEW, "2.00", "Review"), "fixture");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("comp-other", "comp-other",
                ReservationDecision.NEED_REVIEW, "1.00", "Review"), "fixture");
        var request = new CompensateHoldDTO("comp-decision", "comp-hold", CompensateHoldDTO.EvidenceOutcome.NO_EXTERNAL_EFFECT_CONFIRMED,
                "reconciliation-001", "a".repeat(64), "Merchant obligation voided and reconciled");
        assertThatThrownBy(() -> accountService.compensateHold(request, "user:operator"))
                .isInstanceOf(ResponseStatusException.class);
        accountService.reviewHold(new ReviewHoldDTO("comp-reject", "comp-hold", ReviewHoldDTO.Decision.REJECT, "Rejected"), "user:operator");
        var result = accountService.compensateHold(request, "user:operator");
        assertThat(result.status()).isEqualTo(ReservationStatus.NEED_REVIEW);
        assertThat(result.remainingAmount()).isEqualTo("4.00");
        assertThat(accountService.compensateHold(request, "user:operator")).isEqualTo(result);
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("6.00");
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("10.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = 'comp-decision'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT compensation_evidence_ref FROM account_review_hold WHERE operation_id = 'comp-hold'",
                String.class)).isEqualTo("reconciliation-001");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE operation_id = 'comp-decision' AND event_type='RESERVATION_REVIEW_COMPENSATED'", Integer.class)).isEqualTo(1);
        assertThatThrownBy(() -> accountService.compensateHold(request, "user:other"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
        assertThat(reconciliationService.reconcile().unbalancedJournalIds()).isEmpty();
    }

    @Test
    void compensationRollsBackEvidenceBalanceAndJournalWhenOutboxFails() {
        var request = prepareRejectedCompensation();
        JdbcTemplate failingJdbc = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... parameters) {
                if (sql.startsWith("INSERT INTO account_outbox")) throw new TransientDataAccessResourceException("injected failure");
                return super.update(sql, parameters);
            }
        };
        var failing = new AccountDomainService(failingJdbc, new AccountReviewHoldMapper(failingJdbc), transactionManager, objectMapper);
        assertThatThrownBy(() -> failing.compensateHold(request, "user:operator"))
                .isInstanceOf(TransientDataAccessResourceException.class);
        assertThat(jdbc.queryForObject("SELECT review_status FROM account_review_hold WHERE operation_id = ?",
                String.class, request.holdOperationId())).isEqualTo("COMPENSATING");
        assertThat(jdbc.queryForObject("SELECT compensation_operation_id FROM account_review_hold WHERE operation_id = ?",
                String.class, request.holdOperationId())).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id = ?",
                Integer.class, request.operationId())).isZero();
        assertThat(accountService.compensateHold(request, "user:operator").remainingAmount()).isEqualTo("4.00");
        assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
    }

    @Test
    void competingCompensationOperationsReleaseTheHoldOnlyOnce() throws Exception {
        var request = prepareRejectedCompensation();
        var other = new CompensateHoldDTO("competing-compensation", request.holdOperationId(), request.outcome(),
                request.evidenceRef(), request.evidenceSha256(), request.reason());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> attemptCompensation(request, start));
            var second = executor.submit(() -> attemptCompensation(other, start));
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("COMPENSATED", "CONFLICT");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_journal WHERE operation_id IN (?, ?)",
                Integer.class, request.operationId(), other.operationId())).isEqualTo(1);
        assertThat(reconciliationService.reconcile().accountMismatches()).isEmpty();
    }

    private String attemptCompensation(CompensateHoldDTO request, CountDownLatch start) throws Exception {
        start.await();
        try {
            accountService.compensateHold(request, "user:operator");
            return "COMPENSATED";
        } catch (ResponseStatusException conflict) {
            if (conflict.getStatusCode().value() == 409) return "CONFLICT";
            throw conflict;
        }
    }

    private CompensateHoldDTO prepareRejectedCompensation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("comp-setup-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "comp-setup-credit"), "fixture");
        var reservation = accountService.createReservation(new CreateReservationDTO("comp-setup-reserve", account.accountId(),
                card.cardId(), "terminal-comp", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "fixture");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("comp-setup-hold", "comp-setup-hold",
                ReservationDecision.NEED_REVIEW, "2.00", "Review"), "fixture");
        accountService.reviewHold(new ReviewHoldDTO("comp-setup-reject", "comp-setup-hold", ReviewHoldDTO.Decision.REJECT, "Rejected"), "user:operator");
        return new CompensateHoldDTO("comp-setup-decision", "comp-setup-hold", CompensateHoldDTO.EvidenceOutcome.NO_EXTERNAL_EFFECT_CONFIRMED,
                "reconciliation-001", "a".repeat(64), "Merchant obligation voided and reconciled");
    }

    private String attemptReviewDecision(String operationId, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            accountService.reviewHold(new ReviewHoldDTO(operationId, "review-race-hold",
                    ReviewHoldDTO.Decision.APPROVE, "Verified"), "reviewer-1");
            return "POSTED";
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value() == 409) return "CONFLICT";
            throw exception;
        }
    }

    @Test
    void concurrentOfflineReviewsCannotAllocateMoreThanTheReservation() throws Exception {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("review-limit-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "review-limit-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("review-limit-reserve", account.accountId(),
                card.cardId(), "terminal-1", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> attemptReview(reservation.reservationId(), "review-limit-1", ready, start));
            var second = executor.submit(() -> attemptReview(reservation.reservationId(), "review-limit-2", ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(java.util.List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("NEED_REVIEW", "CONFLICT");
        }
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_review_hold WHERE reservation_id = ?",
                Integer.class, reservation.reservationId().toString())).isEqualTo(1);
    }

    @Test
    void lostOfflineHoldResponseReturnsTheOriginalReviewWithoutDoubleAllocation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("review-retry-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "review-retry-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("review-retry-reserve", account.accountId(),
                card.cardId(), "terminal-1", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        var hold = new SettleReservationDTO("review-retry-1", "offline-retry-1", ReservationDecision.NEED_REVIEW,
                "4.00", "Offline review");
        var first = accountService.settleReservation(reservation.reservationId(), hold, "device");
        assertThat(accountService.settleReservation(reservation.reservationId(), hold, "device")).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM account_review_hold WHERE reservation_id = ?",
                BigDecimal.class, reservation.reservationId().toString())).isEqualByComparingTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
    }

    @Test
    void offlineSourceCannotBeSettledAndHeldAsSeparateOperations() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("source-reuse-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "source-reuse-credit-source"), "payment-adapter");
        var first = accountService.createReservation(new CreateReservationDTO("source-reuse-first", account.accountId(),
                card.cardId(), "terminal-1", "4.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        var second = accountService.createReservation(new CreateReservationDTO("source-reuse-second", account.accountId(),
                card.cardId(), "terminal-2", "4.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        accountService.settleReservation(first.reservationId(), new SettleReservationDTO("source-reuse-posted",
                "offline-shared-source", ReservationDecision.POSTED, "2.00", "Posted"), "transaction");
        assertThatThrownBy(() -> accountService.settleReservation(second.reservationId(), new SettleReservationDTO(
                "source-reuse-review", "offline-shared-source", ReservationDecision.NEED_REVIEW, "2.00", "Review"), "device"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(accountService.getReservation(second.reservationId()).status()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
    }

    @Test
    void legacyReviewWithoutAllocationsRemainsFrozenUntilReconciled() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("legacy-review-credit", account.accountId(), "5.00", CurrencyCode.CNY,
                "TOP_UP", "legacy-review-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("legacy-review-reserve", account.accountId(),
                card.cardId(), "terminal-1", "5.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        jdbc.update("UPDATE account_reservation SET status = 'NEED_REVIEW' WHERE reservation_id = ?",
                reservation.reservationId().toString());
        assertThatThrownBy(() -> accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO(
                "legacy-review-new", "legacy-review-source", ReservationDecision.NEED_REVIEW, "1.00", "Review"), "device"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("5.00");
    }

    private String attemptReview(UUID reservationId, String operationId, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            accountService.settleReservation(reservationId, new SettleReservationDTO(operationId, operationId,
                    ReservationDecision.NEED_REVIEW, "4.00", "Offline review"), "device");
            return "NEED_REVIEW";
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value() == 409) return "CONFLICT";
            throw exception;
        }
    }

    @Test
    void reviewRequiredReservationCannotBeReleasedOrSettledByOrdinaryCommands() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("review-hold-credit", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "review-hold-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("review-hold-reserve", account.accountId(),
                card.cardId(), "terminal-1", "6.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "transaction");
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO("review-hold-mark",
                "offline-review-hold", ReservationDecision.NEED_REVIEW, "2.00", "Risk review"), "device");
        assertThatThrownBy(() -> accountService.releaseReservation(reservation.reservationId(), new ReleaseReservationDTO(
                "review-hold-release", "1.00", "Attempt release"), "transaction"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO(
                "review-hold-settle", "offline-review-hold", ReservationDecision.POSTED, "2.00", "Attempt settlement"), "device"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(accountService.getReservation(reservation.reservationId()).status()).isEqualTo(ReservationStatus.NEED_REVIEW);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
    }

    @Test
    void holdsReservationsThroughReviewAndBalancesPartialSettlementAndRelease() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("credit-reserve", account.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "top-up-reserve"), "payment-adapter");
        var request = new CreateReservationDTO("reserve-1", account.accountId(), card.cardId(), "terminal-1",
                "6.00", CurrencyCode.CNY, 3L, Instant.now().plusSeconds(3600));

        var reservation = accountService.createReservation(request, "transaction");
        assertThat(accountService.createReservation(request, "transaction")).isEqualTo(reservation);
        assertThat(accountService.getOperation("reserve-1").operationType())
                .isEqualTo(com.onecard.account.api.dto.AccountOperationType.RESERVATION);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");

        var reviewed = accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO(
                "review-1", "offline-tx-1", ReservationDecision.NEED_REVIEW, "2.00", "Risk review"), "device");
        assertThat(reviewed.status()).isEqualTo(ReservationStatus.NEED_REVIEW);
        var reviewOperation = accountService.getOperation("review-1");
        assertThat(reviewOperation.status()).isEqualTo(com.onecard.account.api.dto.OperationStatus.NEED_REVIEW);
        assertThat(reviewOperation.journalId()).isNull();
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");

        assertThatThrownBy(() -> accountService.releaseReservation(reservation.reservationId(), new ReleaseReservationDTO(
                "review-release-blocked", "1.00", "Review unresolved"), "transaction"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");

        var regularAccount = createAccount();
        var regularCard = registerAndBind(regularAccount.accountId());
        accountService.credit(new CreditFundsDTO("regular-reserve-credit", regularAccount.accountId(), "10.00", CurrencyCode.CNY,
                "TOP_UP", "regular-reserve-credit-source"), "payment-adapter");
        var regularReservation = accountService.createReservation(new CreateReservationDTO("regular-reserve",
                regularAccount.accountId(), regularCard.cardId(), "terminal-2", "6.00", CurrencyCode.CNY, 1L,
                Instant.now().plusSeconds(3600)), "transaction");
        accountService.releaseReservation(regularReservation.reservationId(), new ReleaseReservationDTO(
                "release-1", "1.00", "Risk rejected one unit"), "transaction");
        var settled = accountService.settleReservation(regularReservation.reservationId(), new SettleReservationDTO(
                "settle-1", "offline-tx-regular", ReservationDecision.POSTED, "5.00", "Approved settlement"), "transaction");
        assertThat(accountService.getOperation("settle-1").operationType())
                .isEqualTo(com.onecard.account.api.dto.AccountOperationType.RESERVATION_SETTLEMENT);

        assertThat(settled.remainingAmount()).isEqualTo("0.00");
        assertThat(settled.status()).isEqualTo(ReservationStatus.PARTIALLY_CLOSED);
        assertThat(accountService.getBalance(regularAccount.accountId()).bookBalance()).isEqualTo("5.00");
        assertThat(accountService.getBalance(regularAccount.accountId()).availableBalance()).isEqualTo("5.00");
        assertThat(accountService.getBalance(regularAccount.accountId()).reservedBalance()).isEqualTo("0.00");
        assertThat(jdbc.queryForObject(
                "SELECT SUM(debit_amount - credit_amount) FROM account_journal_line l "
                        + "JOIN account_journal j ON j.journal_id = l.journal_id "
                        + "WHERE j.account_id = ?",
                BigDecimal.class, regularAccount.accountId().toString())).isEqualByComparingTo("0.00");

        assertThatThrownBy(() -> accountService.settleReservation(regularReservation.reservationId(), new SettleReservationDTO(
                "review-after-terminal", "offline-tx-1", ReservationDecision.NEED_REVIEW, "1.00", "Reopen"),
                "transaction"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(accountService.getReservation(regularReservation.reservationId()).status())
                .isEqualTo(ReservationStatus.PARTIALLY_CLOSED);
    }

    @Test
    void permanentReservationKeepsItsFundsReservedUntilExplicitSettlementOrRelease() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("permanent-reserve-credit", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "permanent-reserve-credit-source"), "payment-adapter");

        var reservation = accountService.createReservation(new CreateReservationDTO("permanent-reserve",
                account.accountId(), card.cardId(), "terminal-permanent", "6.00", CurrencyCode.CNY, 1L, null),
                "transaction");

        assertThat(reservation.expiresAt()).isNull();
        assertThat(reservation.status()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("4.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
    }

    @Test
    void onlineDebitUsesAvailableBalanceBeforeMatchingTerminalReservation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("online-reserve-credit", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "online-reserve-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("online-reserve-create",
                account.accountId(), card.cardId(), "terminal-online", "6.00", CurrencyCode.CNY, 4L,
                Instant.now().plusSeconds(3600)), "transaction");

        var result = accountService.debitCommand(new DebitFundsDTO("online-reserve-debit", account.accountId(),
                card.cardId(), "8.00", CurrencyCode.CNY, "DEVICE_CONSUMPTION", "online-reserve-source",
                reservation.reservationId(), "terminal-online", 4L), "transaction");

        assertThat(result.status()).isEqualTo(com.onecard.account.api.dto.DebitCommandStatus.POSTED);
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("2.00");
        assertThat(accountService.getBalance(account.accountId()).availableBalance()).isEqualTo("0.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("2.00");
        assertThat(accountService.getReservation(reservation.reservationId()).remainingAmount()).isEqualTo("2.00");
        assertThat(jdbc.queryForObject(
                "SELECT SUM(debit_amount - credit_amount) FROM account_journal_line l "
                        + "JOIN account_journal j ON j.journal_id = l.journal_id "
                        + "WHERE j.operation_id = ?",
                BigDecimal.class, "online-reserve-debit")).isEqualByComparingTo("0.00");
    }

    @Test
    void onlineDebitCannotUseAnotherTerminalReservation() {
        var account = createAccount();
        var card = registerAndBind(account.accountId());
        accountService.credit(new CreditFundsDTO("wrong-terminal-credit", account.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "wrong-terminal-credit-source"), "payment-adapter");
        var reservation = accountService.createReservation(new CreateReservationDTO("wrong-terminal-reserve",
                account.accountId(), card.cardId(), "terminal-bound", "6.00", CurrencyCode.CNY, 4L,
                Instant.now().plusSeconds(3600)), "transaction");

        var result = accountService.debitCommand(new DebitFundsDTO("wrong-terminal-debit", account.accountId(),
                card.cardId(), "8.00", CurrencyCode.CNY, "DEVICE_CONSUMPTION", "wrong-terminal-source",
                reservation.reservationId(), "terminal-other", 4L), "transaction");

        assertThat(result.status()).isEqualTo(com.onecard.account.api.dto.DebitCommandStatus.REJECTED);
        assertThat(result.reason()).isEqualTo("RESERVATION_NOT_AUTHORIZED");
        assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("10.00");
        assertThat(accountService.getBalance(account.accountId()).reservedBalance()).isEqualTo("6.00");
        assertThat(accountService.getReservation(reservation.reservationId()).remainingAmount()).isEqualTo("6.00");
    }

    private String attemptDebit(UUID accountId, UUID cardId, String operationId, String sourceRef,
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            accountService.debit(new DebitFundsDTO(operationId, accountId, cardId, "7.00", CurrencyCode.CNY,
                    "SALE", sourceRef), "transaction");
            return "POSTED";
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value() == 409) return "CONFLICT";
            throw exception;
        }
    }

    private String attemptReservation(UUID accountId, UUID cardId, String operationId, String deviceId,
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            accountService.createReservation(new CreateReservationDTO(operationId, accountId, cardId, deviceId,
                    "7.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "device");
            return "POSTED";
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value() == 409) return "CONFLICT";
            throw exception;
        }
    }

    private String attemptSettlement(UUID reservationId, String operationId, String sourceRef,
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            accountService.settleReservation(reservationId, new SettleReservationDTO(operationId, sourceRef,
                    ReservationDecision.POSTED, "5.00", "Concurrent settlement"), "transaction");
            return "POSTED";
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value() == 409) return "CONFLICT";
            throw exception;
        }
    }

    private com.onecard.account.api.dto.AccountVO createAccount() {
        String subject = "subject-" + UUID.randomUUID();
        return accountService.createAccount(new CreateAccountDTO(
                "create-" + UUID.randomUUID(), "campus-directory", subject, CurrencyCode.CNY), "card-admin");
    }

    private com.onecard.account.api.dto.CardVO registerAndBind(UUID accountId) {
        var card = accountService.registerCard(new RegisterCardDTO(
                "register-" + UUID.randomUUID(), "campus-issuer", "opaque-token-" + UUID.randomUUID()), "card-admin");
        return accountService.bindCard(accountId, card.cardId(),
                new BindCardDTO("bind-" + UUID.randomUUID(), "Initial assignment"), "card-admin");
    }

    private static ReverseFundsDTO reverse(String operationId, UUID accountId, String originalOperationId,
            String amount, String sourceRef) {
        return new ReverseFundsDTO(operationId, accountId, originalOperationId, amount, CurrencyCode.CNY,
                "REFUND", sourceRef, "Customer refund");
    }

    private static ReverseCreditFundsDTO reverseCredit(String operationId, UUID accountId, String originalOperationId,
            String amount, String sourceRef) {
        return new ReverseCreditFundsDTO(operationId, accountId, originalOperationId, amount, CurrencyCode.CNY,
                "PAYMENT_REFUND", sourceRef, "Confirmed channel refund");
    }
}
