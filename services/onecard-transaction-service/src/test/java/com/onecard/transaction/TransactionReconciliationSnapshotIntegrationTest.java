package com.onecard.transaction;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationType;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.onecard.transaction.service.TransactionReconciliationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "service.auth-test-target-url=127.0.0.1:1")
@ActiveProfiles("test")
class TransactionReconciliationSnapshotIntegrationTest {

    private static final Instant FROM = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-01-02T00:00:00Z");
    private static final Instant CREATED_AT = Instant.parse("2026-01-01T12:00:00.123456Z");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionReconciliationService reconciliationService;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:transaction_reconciliation_it;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=TRUE");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.flyway.table", () -> "flyway_transaction_reconciliation_it");
        registry.add("spring.flyway.create-schemas", () -> false);
    }

    @BeforeEach
    void clearOperations() {
        jdbc.update("DELETE FROM device_consumption_inbox WHERE operation_id LIKE 'reconciliation-%'");
        jdbc.update("DELETE FROM offline_transaction WHERE operation_id LIKE 'reconciliation-%'");
        jdbc.update("DELETE FROM transaction_debit WHERE operation_id LIKE 'reconciliation-%'");
        jdbc.update("DELETE FROM transaction_credit WHERE operation_id LIKE 'reconciliation-%'");
    }

    @Test
    void returnsDebitAndCreditRowsInStablePagesWithTheirSourceAndJournalIdentity() {
        UUID accountId = UUID.randomUUID();
        UUID debitJournalId = UUID.randomUUID();
        UUID creditJournalId = UUID.randomUUID();
        insertDebit("reconciliation-debit", accountId, debitJournalId);
        insertCredit("reconciliation-credit", accountId, creditJournalId);
        Instant snapshotAt = CREATED_AT.plusSeconds(1);

        var firstPage = reconciliationService.findSnapshots(
                new TransactionReconciliationQuery(FROM, TO, null, null, null, 1, snapshotAt));

        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.items().getFirst().recordType()).isEqualTo(TransactionReconciliationType.DEBIT);
        assertThat(firstPage.items().getFirst().operationId()).isEqualTo("reconciliation-debit");
        assertThat(firstPage.items().getFirst().accountId()).isEqualTo(accountId);
        assertThat(firstPage.items().getFirst().amount()).isEqualByComparingTo(new BigDecimal("3.25"));
        assertThat(firstPage.items().getFirst().journalId()).isEqualTo(debitJournalId);
        assertThat(firstPage.items().getFirst().occurredAt())
                .isEqualTo(Instant.parse("2026-01-01T11:59:00Z"));
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(firstPage.snapshotAt()).isEqualTo(snapshotAt);
        assertThat(firstPage.completeThrough()).isEqualTo(snapshotAt);
        assertThat(firstPage.complete()).isFalse();

        insertDebit("reconciliation-after-watermark", accountId, UUID.randomUUID(), snapshotAt.plusSeconds(1));

        var lastPage = reconciliationService.findSnapshots(new TransactionReconciliationQuery(FROM, TO,
                firstPage.nextCreatedAt(), firstPage.nextOperationId(), firstPage.nextRecordType(), 1,
                firstPage.snapshotAt()));

        assertThat(lastPage.items()).hasSize(1);
        assertThat(lastPage.items().getFirst().recordType()).isEqualTo(TransactionReconciliationType.CREDIT);
        assertThat(lastPage.items().getFirst().operationId()).isEqualTo("reconciliation-credit");
        assertThat(lastPage.items().getFirst().journalId()).isEqualTo(creditJournalId);
        assertThat(lastPage.items().getFirst().occurredAt()).isNull();
        assertThat(lastPage.hasMore()).isFalse();
        assertThat(lastPage.items()).noneMatch(item -> item.operationId().equals("reconciliation-after-watermark"));
        assertThat(lastPage.snapshotAt()).isEqualTo(firstPage.snapshotAt());
        assertThat(lastPage.completeThrough()).isEqualTo(snapshotAt);
        assertThat(lastPage.complete()).isFalse();
        assertThat(lastPage.nextCreatedAt()).isNull();
    }

    @Test
    void rejectsInvalidRangeAndIncompleteCursor() {
        assertThatThrownBy(() -> reconciliationService.findSnapshots(
                new TransactionReconciliationQuery(TO, FROM, null, null, null, 100, null)))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> reconciliationService.findSnapshots(
                new TransactionReconciliationQuery(FROM, TO, CREATED_AT, null, null, 100, CREATED_AT)))
                .isInstanceOf(BizException.class);
    }

    @Test
    void marksSnapshotCompleteWhenWatermarkCoversTheRequestedRange() {
        Instant to = Instant.now().minusSeconds(1);
        Instant from = to.minusSeconds(30);

        var page = reconciliationService.findSnapshots(new TransactionReconciliationQuery(
                from, to, null, null, null, 100, to));

        assertThat(page.items()).isEmpty();
        assertThat(page.hasMore()).isFalse();
        assertThat(page.snapshotAt()).isEqualTo(to);
        assertThat(page.completeThrough()).isEqualTo(to);
        assertThat(page.complete()).isTrue();
    }

    @Test
    void includesTerminalSequenceReservationAndStableDeviceMessageIdentity() {
        String operationId = "reconciliation-offline";
        UUID accountId = UUID.randomUUID();
        UUID cardId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        Instant createdAt = CREATED_AT.plusMillis(2);
        jdbc.update("INSERT INTO offline_transaction (operation_id, tenant_id, terminal_id, local_sequence, "
                        + "reservation_id, account_id, card_id, amount, currency, token_version, occurred_at, state, "
                        + "create_time, update_time) VALUES (?, 'tenant-a', 'terminal-a', 42, ?, ?, ?, 2.50, "
                        + "'CNY', 7, ?, 'POSTED', ?, ?)",
                operationId, reservationId.toString(), accountId.toString(), cardId.toString(),
                "2026-01-01T11:58:00Z", Timestamp.from(createdAt), Timestamp.from(createdAt));
        jdbc.update("INSERT INTO device_consumption_inbox (message_id, tenant_id, terminal_id, local_seq_no, "
                        + "payload_digest, operation_id, processing_status) VALUES (?, 'tenant-a', 'terminal-a', "
                        + "42, ?, ?, 'PROCESSED')",
                messageId.toString(), "a".repeat(64), operationId);

        var page = reconciliationService.findSnapshots(new TransactionReconciliationQuery(FROM, TO,
                null, null, null, 100, null));

        var offline = page.items().stream()
                .filter(item -> item.recordType() == TransactionReconciliationType.OFFLINE_CONSUMPTION)
                .findFirst().orElseThrow();
        assertThat(offline.operationId()).isEqualTo(operationId);
        assertThat(offline.accountId()).isEqualTo(accountId);
        assertThat(offline.cardId()).isEqualTo(cardId);
        assertThat(offline.amount()).isEqualByComparingTo("2.50");
        assertThat(offline.occurredAt()).isEqualTo(Instant.parse("2026-01-01T11:58:00Z"));
        assertThat(offline.createdAt()).isEqualTo(createdAt);
        assertThat(offline.tenantId()).isEqualTo("tenant-a");
        assertThat(offline.terminalId()).isEqualTo("terminal-a");
        assertThat(offline.localSequence()).isEqualTo(42L);
        assertThat(offline.reservationId()).isEqualTo(reservationId);
        assertThat(offline.messageId()).isEqualTo(messageId);
        assertThat(offline.reservationReleaseOperationId()).isEqualTo("offline-reconcile:" + UUID.nameUUIDFromBytes(
                operationId.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(offline.sourceRef()).isNull();
    }

    private void insertDebit(String operationId, UUID accountId, UUID journalId) {
        insertDebit(operationId, accountId, journalId, CREATED_AT);
    }

    private void insertDebit(String operationId, UUID accountId, UUID journalId, Instant createdAt) {
        jdbc.update("INSERT INTO transaction_debit (operation_id, account_id, card_id, amount, currency, source_type, "
                        + "source_ref, occurred_at, state, journal_id, account_protocol, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, 'CNY', 'SALE', ?, ?, 'COMPLETED', ?, 'COMMAND', ?, ?)",
                operationId, accountId.toString(), UUID.randomUUID().toString(), new BigDecimal("3.25"),
                operationId + "-source", Timestamp.from(Instant.parse("2026-01-01T11:59:00Z")),
                journalId.toString(), Timestamp.from(createdAt), Timestamp.from(createdAt));
    }

    private void insertCredit(String operationId, UUID accountId, UUID journalId) {
        jdbc.update("INSERT INTO transaction_credit (operation_id, account_id, amount, currency, source_type, "
                        + "source_ref, state, journal_id, create_time, update_time) "
                        + "VALUES (?, ?, ?, 'CNY', 'TOP_UP', ?, 'COMPLETED', ?, ?, ?)",
                operationId, accountId.toString(), new BigDecimal("5.00"), operationId + "-source",
                journalId.toString(), Timestamp.from(CREATED_AT.plusMillis(1)), Timestamp.from(CREATED_AT.plusMillis(1)));
    }
}
