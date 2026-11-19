package com.onecard.account.config;

import com.onecard.account.service.AccountDomainService;
import com.onecard.account.service.AccountOutboxRelay;
import com.onecard.account.service.AccountEventPublisher;

import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import org.flywaydb.core.Flyway;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AccountOutboxRelayRocketMqIntegrationTest {

    private static final String DATABASE_URL = "jdbc:h2:mem:account_outbox_rocketmq_"
            + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=TRUE";

    private HikariDataSource dataSource;

    @AfterEach
    void closeDataSource() {
        if (dataSource != null) dataSource.close();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ACCOUNT_ROCKETMQ_TEST_ENABLED", matches = "true")
    void retriesStoredOutboxAfterPublisherFailureAndPublishesToRocketMq() throws Exception {
        String namesrvAddr = System.getenv("ACCOUNT_ROCKETMQ_NAMESRV_ADDR");
        if (namesrvAddr == null || namesrvAddr.isBlank()) {
            throw new IllegalStateException("ACCOUNT_ROCKETMQ_NAMESRV_ADDR is required for this integration test");
        }
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String accountOperationId = "outbox-retry-account-" + suffix;
        String creditOperationId = "outbox-retry-credit-" + suffix;

        dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(DATABASE_URL);
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        var transactionManager = new DataSourceTransactionManager(dataSource);
        AccountDomainService accountService = new AccountDomainService(jdbc, new com.onecard.account.mapper.AccountReviewHoldMapper(jdbc),
                transactionManager, JsonMapper.builder().build());

        var account = accountService.createAccount(new CreateAccountDTO(
                accountOperationId, "test-directory", "subject-" + UUID.randomUUID(), CurrencyCode.CNY),
                "card-admin");
        accountService.credit(new CreditFundsDTO(creditOperationId, account.accountId(), "4.00", CurrencyCode.CNY,
                "TOP_UP", "outbox-retry-source-" + suffix), "payment-adapter");
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED' WHERE operation_id <> ?",
                creditOperationId);
        String eventId = jdbc.queryForObject("SELECT event_id FROM account_outbox WHERE operation_id = ?",
                String.class, creditOperationId);

        AccountOutboxRelay failedRelay = new AccountOutboxRelay(jdbc, transactionManager,
                event -> { throw new IllegalStateException("publisher unavailable"); }, 10, 5);
        failedRelay.publishPending();

        assertThat(jdbc.queryForMap("SELECT delivery_status, attempts FROM account_outbox WHERE event_id = ?", eventId))
                .containsEntry("DELIVERY_STATUS", "PENDING")
                .containsEntry("ATTEMPTS", 1);

        String topic = "onecard-account-relay-it-" + suffix;
        LinkedBlockingQueue<MessageExt> received = new LinkedBlockingQueue<>();
        DefaultMQProducer producer = new DefaultMQProducer("onecard-account-relay-it-" + suffix);
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer("onecard-account-relay-consumer-it-" + suffix);
        producer.setNamesrvAddr(namesrvAddr);
        consumer.setNamesrvAddr(namesrvAddr);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.subscribe(topic, "*");
        consumer.registerMessageListener((List<MessageExt> messages, ConsumeConcurrentlyContext context) -> {
            received.addAll(messages);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });

        try {
            producer.start();
            producer.send(new Message(topic, "WARMUP", "warmup-" + suffix,
                    "warmup".getBytes(StandardCharsets.UTF_8)));
            consumer.start();
            AccountEventPublisher publisher = new AccountOutboxConfiguration()
                    .accountEventPublisher(producer, JsonMapper.builder().build(), topic, "");
            AccountOutboxRelay recoveredRelay = new AccountOutboxRelay(jdbc, transactionManager, publisher, 10, 5);
            jdbc.update("UPDATE account_outbox SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00' "
                    + "WHERE event_id = ?", eventId);
            recoveredRelay.publishPending();

            assertThat(jdbc.queryForMap("SELECT delivery_status, attempts FROM account_outbox WHERE event_id = ?",
                    eventId))
                    .containsEntry("DELIVERY_STATUS", "PUBLISHED")
                    .containsEntry("ATTEMPTS", 2);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            MessageExt message = null;
            while (message == null && System.nanoTime() < deadline) {
                MessageExt candidate = received.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (candidate != null && eventId.equals(candidate.getKeys())) message = candidate;
            }
            assertThat(message).isNotNull();
            assertThat(message.getKeys()).isEqualTo(eventId);
            assertThat(new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                    .contains(eventId, "FUNDS_CREDITED");
        } finally {
            consumer.shutdown();
            producer.shutdown();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ACCOUNT_ROCKETMQ_FAULT_TEST_ENABLED", matches = "true")
    void retriesAfterRealBrokerOutageAndDeliversTheStoredEvent() throws Exception {
        String namesrvAddr = System.getenv("ACCOUNT_ROCKETMQ_NAMESRV_ADDR");
        Path coordination = Path.of(System.getenv("ACCOUNT_ROCKETMQ_FAULT_DIR"));
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String topic = "onecard-account-fault-it-" + suffix;
        dataSource = new HikariDataSource();
        if ("true".equals(System.getenv("ACCOUNT_ROCKETMQ_OCEANBASE_ENABLED"))) {
            dataSource.setJdbcUrl(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_URL"));
            dataSource.setUsername(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_USERNAME"));
            dataSource.setPassword(System.getenv("ONECARD_ACCOUNT_LEDGER_IT_PASSWORD"));
            Flyway.configure().dataSource(dataSource.getJdbcUrl(), System.getenv("ONECARD_DB_IT_MIGRATION_USER"),
                    System.getenv("ONECARD_DB_IT_MIGRATION_PASSWORD"))
                    .locations("classpath:db/migration").load().migrate();
        } else {
            dataSource.setJdbcUrl(DATABASE_URL);
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        }
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        var transactionManager = new DataSourceTransactionManager(dataSource);
        var accountService = new AccountDomainService(jdbc, new com.onecard.account.mapper.AccountReviewHoldMapper(jdbc), transactionManager, JsonMapper.builder().build());
        String accountOperationId = "fault-account-" + suffix;
        var account = accountService.createAccount(new CreateAccountDTO(accountOperationId,
                "test-directory", "subject-" + suffix, CurrencyCode.CNY), "card-admin");
        String operationId = "fault-credit-" + suffix;
        accountService.credit(new CreditFundsDTO(operationId, account.accountId(), "4.00", CurrencyCode.CNY,
                "TOP_UP", "fault-source-" + suffix), "payment-adapter");
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED' WHERE operation_id = ?", accountOperationId);
        String eventId = jdbc.queryForObject("SELECT event_id FROM account_outbox WHERE operation_id = ?",
                String.class, operationId);

        LinkedBlockingQueue<MessageExt> received = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<String> duplicateDeliveries = new LinkedBlockingQueue<>();
        JdbcTemplate schemaJdbc = jdbc;
        if ("true".equals(System.getenv("ACCOUNT_ROCKETMQ_OCEANBASE_ENABLED"))) {
            schemaJdbc = new JdbcTemplate(new DriverManagerDataSource(dataSource.getJdbcUrl(),
                    System.getenv("ONECARD_DB_IT_MIGRATION_USER"), System.getenv("ONECARD_DB_IT_MIGRATION_PASSWORD")));
        }
        schemaJdbc.execute("CREATE TABLE account_event_test_inbox (event_id VARCHAR(128) PRIMARY KEY)");
        schemaJdbc.execute("CREATE TABLE account_event_test_effect (event_id VARCHAR(128) PRIMARY KEY)");
        var inboxTransaction = new TransactionTemplate(transactionManager);
        var failBeforeCommit = new AtomicBoolean(true);
        var beforeCommitRollbacks = new AtomicInteger();
        var afterCommitFailures = new AtomicInteger();
        var writer = Executors.newSingleThreadExecutor();
        var outageWritesCompleted = new CountDownLatch(1);
        var resumeWrites = new CountDownLatch(1);
        var brokerRecovered = new CountDownLatch(1);
        var writesCompleted = new AtomicInteger();
        DefaultMQProducer producer = new DefaultMQProducer("onecard-account-fault-producer-" + suffix);
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer("onecard-account-fault-consumer-" + suffix);
        producer.setNamesrvAddr(namesrvAddr);
        producer.setSendMsgTimeout(3000);
        consumer.setNamesrvAddr(namesrvAddr);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.subscribe(topic, "*");
        consumer.registerMessageListener((List<MessageExt> messages, ConsumeConcurrentlyContext context) -> {
            try {
                for (MessageExt message : messages) {
                    if (eventId.equals(message.getKeys())) {
                        if (failBeforeCommit.compareAndSet(true, false)) {
                            try {
                                inboxTransaction.executeWithoutResult(status -> {
                                    jdbc.update("INSERT INTO account_event_test_inbox (event_id) VALUES (?)", eventId);
                                    jdbc.update("INSERT INTO account_event_test_effect (event_id) VALUES (?)", eventId);
                                    throw new IllegalStateException("Simulated failure before consumer commit");
                                });
                            } catch (IllegalStateException expected) {
                                if (jdbc.queryForObject("SELECT COUNT(*) FROM account_event_test_inbox WHERE event_id = ?",
                                        Integer.class, eventId) != 0 || jdbc.queryForObject(
                                        "SELECT COUNT(*) FROM account_event_test_effect WHERE event_id = ?",
                                        Integer.class, eventId) != 0) {
                                    throw new AssertionError("Consumer transaction did not roll back");
                                }
                                beforeCommitRollbacks.incrementAndGet();
                                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                            }
                        }
                        Integer existing = inboxTransaction.execute(status -> {
                            int count = jdbc.queryForObject("SELECT COUNT(*) FROM account_event_test_inbox WHERE event_id = ?",
                                    Integer.class, eventId);
                            if (count == 0) {
                                jdbc.update("INSERT INTO account_event_test_inbox (event_id) VALUES (?)", eventId);
                                jdbc.update("INSERT INTO account_event_test_effect (event_id) VALUES (?)", eventId);
                            }
                            return count;
                        });
                        if (existing == 0 && afterCommitFailures.compareAndSet(0, 1)) {
                            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                        }
                        duplicateDeliveries.add(eventId);
                    }
                    received.add(message);
                }
                return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            } catch (RuntimeException failure) {
                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
            }
        });
        try {
            producer.start();
            producer.send(new Message(topic, "WARMUP", "warmup-" + suffix,
                    "warmup".getBytes(StandardCharsets.UTF_8)));
            consumer.start();
            var publisher = new AccountOutboxConfiguration().accountEventPublisher(producer,
                    JsonMapper.builder().build(), topic, "");
            var relay = new AccountOutboxRelay(jdbc, transactionManager, publisher, 10, 20);
            Files.createFile(coordination.resolve("ready"));
            awaitMarker(coordination.resolve("broker-stopped"));
            relay.publishPending();
            assertThat(jdbc.queryForMap("SELECT delivery_status, attempts FROM account_outbox WHERE event_id = ?", eventId))
                    .containsEntry("DELIVERY_STATUS", "PENDING").containsEntry("ATTEMPTS", 1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE event_id = ? "
                            + "AND next_attempt_at > CURRENT_TIMESTAMP(6)", Integer.class, eventId)).isEqualTo(1);
            var writes = writer.submit(() -> {
                Set<String> events = new HashSet<>();
                events.add(eventId);
                for (int i = 0; i < 100; i++) {
                    String queuedOperation = operationId + "-queued-" + i;
                    accountService.credit(new CreditFundsDTO(queuedOperation, account.accountId(), "0.01", CurrencyCode.CNY,
                            "TOP_UP", "fault-queued-source-" + suffix + "-" + i), "payment-adapter");
                    events.add(jdbc.queryForObject("SELECT event_id FROM account_outbox WHERE operation_id = ?",
                            String.class, queuedOperation));
                    writesCompleted.incrementAndGet();
                    if (i == 19) {
                        outageWritesCompleted.countDown();
                        if (!resumeWrites.await(120, TimeUnit.SECONDS)) throw new IllegalStateException("Recovery not started");
                    }
                    if (i == 39 && !brokerRecovered.await(120, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Broker did not recover");
                    }
                    Thread.sleep(100);
                }
                return events;
            });
            assertThat(outageWritesCompleted.await(90, TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE delivery_status = 'PENDING'",
                    Integer.class)).isEqualTo(21);
            assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("4.20");
            Files.createFile(coordination.resolve("failure-observed"));
            resumeWrites.countDown();
            awaitMarker(coordination.resolve("broker-restarted"));
            assertThat(writesCompleted.get()).isLessThan(100);
            brokerRecovered.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(180);
            while (System.nanoTime() < deadline && (!writes.isDone() || jdbc.queryForObject(
                    "SELECT COUNT(*) FROM account_outbox WHERE delivery_status = 'PENDING'", Integer.class) > 0)) {
                relay.publishPending();
                Thread.sleep(1000);
            }
            Set<String> expectedEvents = writes.get(10, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE delivery_status = 'PENDING'",
                    Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_outbox WHERE delivery_status = 'PUBLISHED'",
                    Integer.class)).isEqualTo(102);
            assertThat(accountService.getBalance(account.accountId()).bookBalance()).isEqualTo("5.00");
            Set<String> receivedEvents = new HashSet<>();
            MessageExt originalMessage = null;
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            while (receivedEvents.size() < expectedEvents.size() && System.nanoTime() < deadline) {
                MessageExt candidate = received.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (candidate != null && expectedEvents.contains(candidate.getKeys())) {
                    assertThat(new String(candidate.getBody(), StandardCharsets.UTF_8)).contains(candidate.getKeys());
                    receivedEvents.add(candidate.getKeys());
                    if (eventId.equals(candidate.getKeys())) originalMessage = candidate;
                }
            }
            assertThat(receivedEvents).containsExactlyInAnyOrderElementsOf(expectedEvents);
            assertThat(originalMessage).isNotNull();
            producer.send(new Message(topic, originalMessage.getTags(), eventId, originalMessage.getBody()));
            assertThat(duplicateDeliveries.poll(120, TimeUnit.SECONDS)).isEqualTo(eventId);
            assertThat(duplicateDeliveries.poll(120, TimeUnit.SECONDS)).isEqualTo(eventId);
            assertThat(beforeCommitRollbacks.get()).isEqualTo(1);
            assertThat(afterCommitFailures.get()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_event_test_inbox WHERE event_id = ?",
                    Integer.class, eventId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_event_test_effect WHERE event_id = ?",
                    Integer.class, eventId)).isEqualTo(1);
        } finally {
            writer.shutdownNow();
            writer.awaitTermination(10, TimeUnit.SECONDS);
            consumer.shutdown();
            producer.shutdown();
        }
    }

    private static void awaitMarker(Path marker) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (!Files.exists(marker) && System.nanoTime() < deadline) Thread.sleep(100);
        assertThat(Files.exists(marker)).as("coordination marker %s", marker).isTrue();
    }
}
