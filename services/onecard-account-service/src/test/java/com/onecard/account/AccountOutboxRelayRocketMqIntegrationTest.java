package com.onecard.account;

import com.onecard.account.api.CreateAccountDTO;
import com.onecard.account.api.CreditFundsDTO;
import com.onecard.account.api.CurrencyCode;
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
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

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
        AccountDomainService accountService = new AccountDomainService(jdbc,
                new DataSourceTransactionManager(dataSource), JsonMapper.builder().build());

        var account = accountService.createAccount(new CreateAccountDTO(
                accountOperationId, "test-directory", "subject-" + UUID.randomUUID(), CurrencyCode.CNY),
                "card-admin");
        accountService.credit(new CreditFundsDTO(creditOperationId, account.accountId(), "4.00", CurrencyCode.CNY,
                "TOP_UP", "outbox-retry-source-" + suffix), "payment-adapter");
        jdbc.update("UPDATE account_outbox SET delivery_status = 'PUBLISHED' WHERE operation_id <> ?",
                creditOperationId);
        String eventId = jdbc.queryForObject("SELECT event_id FROM account_outbox WHERE operation_id = ?",
                String.class, creditOperationId);

        AccountOutboxRelay failedRelay = new AccountOutboxRelay(jdbc,
                event -> { throw new IllegalStateException("publisher unavailable"); }, Clock.systemUTC(), 10, 5);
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
                    .accountEventPublisher(producer, JsonMapper.builder().build(), topic);
            AccountOutboxRelay recoveredRelay = new AccountOutboxRelay(jdbc, publisher, Clock.systemUTC(), 10, 5);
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
}
