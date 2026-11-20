package com.onecard.account.config;

import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.api.dto.ReservationDecision;
import com.onecard.account.api.dto.SettleReservationDTO;
import com.onecard.account.dto.ReviewHoldDTO;
import com.onecard.account.dto.CompensateHoldDTO;
import com.onecard.account.mapper.AccountReviewHoldMapper;
import com.onecard.account.service.AccountDomainService;
import com.onecard.account.service.AccountOutboxRelay;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "ONECARD_REVIEW_MQ_IT_ENABLED", matches = "true")
class AccountReviewOutboxRocketMqIntegrationTest {
    @Test
    void publishesCommittedReviewEventForTransactionConsumer() throws Exception {
        String suffix = UUID.randomUUID().toString();
        try (var dataSource = new HikariDataSource()) {
            String databaseUrl = System.getenv("ONECARD_REVIEW_ACCOUNT_DB_URL");
            boolean useOceanBase = databaseUrl != null && !databaseUrl.isBlank();
            dataSource.setJdbcUrl(useOceanBase ? databaseUrl : "jdbc:h2:mem:review_outbox_" + suffix
                    + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
            dataSource.setUsername(useOceanBase ? required("ONECARD_REVIEW_DB_USER") : "sa");
            dataSource.setPassword(System.getenv().getOrDefault("ONECARD_REVIEW_DB_PASSWORD", ""));
            publishReviewEvent(dataSource, suffix);
        }
    }

    private void publishReviewEvent(HikariDataSource dataSource, String suffix) throws Exception {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        var transaction = new DataSourceTransactionManager(dataSource);
        var json = JsonMapper.builder().build();
        var accountService = new AccountDomainService(jdbc, new AccountReviewHoldMapper(jdbc), transaction, json);
        var account = accountService.createAccount(new CreateAccountDTO("account-" + suffix,
                "review-it", suffix, CurrencyCode.CNY), "fixture");
        var card = accountService.registerCard(new RegisterCardDTO("card-" + suffix, "review-it",
                "test-card-token-" + suffix), "fixture");
        accountService.bindCard(account.accountId(), card.cardId(), new BindCardDTO("bind-" + suffix, "fixture"), "fixture");
        accountService.credit(new CreditFundsDTO("credit-" + suffix, account.accountId(), "5.00", CurrencyCode.CNY,
                "TOP_UP", "source-" + suffix), "fixture");
        String terminalId = "terminal-" + suffix;
        var reservation = accountService.createReservation(new CreateReservationDTO("reserve-" + suffix, account.accountId(),
                card.cardId(), terminalId, "5.00", CurrencyCode.CNY, 1L, Instant.now().plusSeconds(3600)), "fixture");
        String offlineOperation = "offline-" + suffix;
        accountService.settleReservation(reservation.reservationId(), new SettleReservationDTO(offlineOperation,
                offlineOperation, ReservationDecision.NEED_REVIEW, "2.00", "fixture"), "fixture");
        String reviewOperation = "review-" + suffix;
        boolean compensation = "true".equals(System.getenv("ONECARD_REVIEW_COMPENSATION_IT"));
        accountService.reviewHold(new ReviewHoldDTO(reviewOperation, offlineOperation,
                compensation ? ReviewHoldDTO.Decision.REJECT : ReviewHoldDTO.Decision.APPROVE, "fixture"), "reviewer");
        String rejectionOperation = reviewOperation;
        if (compensation) {
            reviewOperation = "compensate-" + suffix;
            accountService.compensateHold(new CompensateHoldDTO(reviewOperation, offlineOperation,
                    CompensateHoldDTO.EvidenceOutcome.NO_EXTERNAL_EFFECT_CONFIRMED, "proof-" + suffix,
                    "a".repeat(64), "Reconciled"), "reviewer");
        }
        String eventId = jdbc.queryForObject("SELECT event_id FROM account_outbox WHERE operation_id = ?",
                String.class, reviewOperation);
        String journalId = jdbc.queryForObject("SELECT journal_id FROM account_journal WHERE operation_id = ?",
                String.class, reviewOperation);
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED' WHERE operation_id NOT IN (?, ?)", reviewOperation, rejectionOperation);
        var producer = new DefaultMQProducer("review-account-it-" + suffix);
        producer.setNamesrvAddr(required("ONECARD_REVIEW_MQ_NAMESRV"));
        try {
            producer.start();
            var publisher = new AccountOutboxConfiguration().accountEventPublisher(producer, json,
                    required("ONECARD_REVIEW_MQ_TOPIC"), required("ONECARD_REVIEW_MQ_PRIVATE_KEY"));
            new AccountOutboxRelay(jdbc, transaction, publisher, 10, 5).publishPending();
            assertThat(jdbc.queryForObject("SELECT delivery_status FROM account_outbox WHERE event_id = ?",
                    String.class, eventId)).isEqualTo("PUBLISHED");
            Files.writeString(Path.of(required("ONECARD_REVIEW_MQ_FIXTURE")), json.writeValueAsString(
                    new Fixture(eventId, journalId, offlineOperation, terminalId, account.accountId(), card.cardId(),
                            reservation.reservationId(), compensation ? "COMPENSATED" : "POSTED")));
        } finally {
            producer.shutdown();
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing integration setting: " + name);
        return value;
    }

    private record Fixture(String eventId, String journalId, String offlineOperation, String terminalId,
            UUID accountId, UUID cardId, UUID reservationId, String state) { }
}
