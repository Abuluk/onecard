package com.onecard.phase6;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.BindCardDTO;
import com.onecard.account.api.dto.CreateAccountDTO;
import com.onecard.account.api.dto.CreateReservationDTO;
import com.onecard.account.api.dto.CreditFundsDTO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.account.api.dto.RegisterCardDTO;
import com.onecard.account.service.AccountDomainService;
import com.onecard.account.service.AccountLedgerReconciliationService;
import com.onecard.account.mapper.AccountReconciliationMapper;
import com.onecard.account.mapper.AccountReviewHoldMapper;
import org.apache.rocketmq.client.QueryResult;
import com.onecard.common.result.Result;
import com.onecard.device.DeviceApplication;
import com.onecard.device.api.DeviceConsumptionDigest;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.entity.DeviceOutboxEvent;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.service.DeviceOutboxRelay;
import com.onecard.transaction.api.TransactionServiceClient;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.mapper.DeviceConsumptionInboxMapper;
import com.onecard.transaction.mapper.OfflineTransactionMapper;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import com.onecard.transaction.service.DeviceConsumptionMessageListener;
import com.onecard.transaction.service.OfflineReviewService;
import com.onecard.transaction.service.TransactionDebitQueryService;
import com.onecard.transaction.service.TransactionDebitService;
import com.onecard.transaction.service.TransactionRiskGate;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.rocketmq.client.consumer.DefaultMQPullConsumer;
import org.apache.rocketmq.client.consumer.PullResult;
import org.apache.rocketmq.client.consumer.PullStatus;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.common.message.MessageQueue;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import javax.sql.DataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = DeviceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "onecard.device.protocol.enabled=true",
        "onecard.device.protocol.listener.enabled=true",
        "onecard.device.protocol.listener.store-type=PKCS12",
        "onecard.security.issuer-uri=http://issuer.test/realms/onecard-dev",
        "onecard.security.audience=onecard-device-service",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/jwks",
        "spring.cloud.openfeign.oauth2.enabled=false",
        "spring.cloud.nacos.config.enabled=false",
        "spring.cloud.nacos.discovery.enabled=false"
})
@ActiveProfiles("test")
class Phase6SystemIntegrationTest {

    private static final String DEVICE_DATABASE = "phase6_device_e2e_" + UUID.randomUUID().toString().replace("-", "");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    Path temporaryDirectory;

    @Autowired
    private JdbcTemplate deviceJdbc;

    @Autowired
    private DeviceOutboxMapper deviceOutboxMapper;

    private final List<HikariDataSource> businessDataSources = new java.util.ArrayList<>();

    @MockitoBean
    private AccountServiceClient accountServiceClient;

    @MockitoBean
    private TransactionServiceClient transactionServiceClient;

    @DynamicPropertySource
    static void deviceProperties(DynamicPropertyRegistry registry) {
        Phase6TlsMaterial tls = TlsHolder.get();
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:" + DEVICE_DATABASE
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.locations", () -> "filesystem:" + repositoryRoot()
                .resolve("services/onecard-device-service/src/main/resources/db/migration").toAbsolutePath()
                .toString().replace("\\", "/"));
        registry.add("spring.cloud.nacos.config.enabled", () -> false);
        registry.add("spring.cloud.nacos.discovery.enabled", () -> false);
        registry.add("onecard.device.protocol.listener.port", tls::port);
        registry.add("onecard.device.protocol.listener.key-store", () -> tls.serverKeyStore().toString());
        registry.add("onecard.device.protocol.listener.key-store-password", () -> "phase6-e2e-test-only");
        registry.add("onecard.device.protocol.listener.trust-store", () -> tls.serverTrustStore().toString());
        registry.add("onecard.device.protocol.listener.trust-store-password", () -> "phase6-e2e-test-only");
        registry.add("onecard.device.protocol.listener.store-type", () -> "PKCS12");
    }

    @AfterAll
    static void removeTlsMaterial() throws Exception {
        TlsHolder.get().delete();
    }

    @AfterEach
    void closeBusinessDataSources() {
        businessDataSources.forEach(HikariDataSource::close);
        businessDataSources.clear();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PHASE6_E2E_ENABLED", matches = "true")
    void carriesTimedOutOnlineDebitThroughDeviceOutboxBrokerTransactionAndAccountLedger() throws Exception {
        String namesrvAddress = requiredEnvironment("PHASE6_E2E_NAMESRV_ADDR");
        String topic = "phase6-terminal-consumption-" + UUID.randomUUID().toString().replace("-", "");
        String consumerGroup = "phase6-e2e-consumer-" + UUID.randomUUID().toString().replace("-", "");
        Phase6BusinessHarness business = createBusinessHarness();
        String tenantId = "phase6-e2e-" + UUID.randomUUID().toString().substring(0, 8);
        String terminalId = "terminal-" + UUID.randomUUID().toString().substring(0, 8);
        AccountFixture account = createAccountFixture(business.account(), terminalId);
        UUID reservationId = account.reservation().reservationId();
        UUID cardId = account.cardId();
        UUID accountId = account.accountId();
        Phase6TlsMaterial tls = TlsHolder.get();
        registerActiveDevice(tenantId, terminalId, tls);
        deviceJdbc.update("INSERT INTO device_offline_policy (tenant_id, terminal_id, card_id, account_id, "
                        + "reservation_id, policy_version, max_transaction_amount, freeze_entries_json) "
                        + "VALUES (?, ?, ?, ?, ?, 1, 5.00, '[]')",
                tenantId, terminalId, cardId.toString(), accountId.toString(), reservationId.toString());

        when(accountServiceClient.getReservation(reservationId))
                .thenAnswer(invocation -> Result.success(business.account().getReservation(reservationId)));

        CountDownLatch onlineResultCommitted = new CountDownLatch(1);
        CountDownLatch onlineResponseReleased = new CountDownLatch(1);
        AtomicReference<RuntimeException> onlineFailure = new AtomicReference<>();
        when(transactionServiceClient.submitDeviceConsumption(any())).thenAnswer(invocation -> {
            TransactionDeviceConsumptionDTO request = invocation.getArgument(0);
            try {
                var debit = business.handler().submitOnline(request);
                onlineResultCommitted.countDown();
                Thread.sleep(2500);
                onlineResponseReleased.countDown();
                return Result.success(new TransactionDebitVO(debit.operationId(), debit.state().name(), debit.journalId(),
                        debit.riskReason(), debit.accountReason()));
            } catch (RuntimeException exception) {
                onlineFailure.set(exception);
                onlineResultCommitted.countDown();
                throw exception;
            }
        });
        when(transactionServiceClient.getDebit(anyString())).thenAnswer(invocation ->
                Result.success(business.query().get(invocation.getArgument(0))));

        DefaultMQProducer producer = new DefaultMQProducer("phase6-e2e-producer-" + UUID.randomUUID());
        DefaultMQPullConsumer consumer = new DefaultMQPullConsumer(consumerGroup);
        boolean producerStarted = false;
        boolean consumerStarted = false;
        producer.setNamesrvAddr(namesrvAddress);
        producer.setSendMsgTimeout(3000);
        consumer.setNamesrvAddr(namesrvAddress);

        try {
            consumer.start();
            consumerStarted = true;
            producer.start();
            producerStarted = true;

            JsonNode simulatorResult = runNodeTerminal(temporaryDirectory, tenantId, terminalId, accountId, cardId,
                    tls, tls.port(), false, true, null, "DEGRADED");
            assertThat(simulatorResult.path("state").asText()).isEqualTo("OFFLINE_QUEUED");
            assertThat(deviceJdbc.queryForObject("SELECT COUNT(*) FROM device_online_debit_intent "
                    + "WHERE tenant_id = ? AND terminal_id = ?", Integer.class, tenantId, terminalId))
                    .as("Node terminal result %s", simulatorResult).isEqualTo(1);
            assertThat(onlineResultCommitted.await(5, TimeUnit.SECONDS)).as("online processing failure=%s",
                    onlineFailure.get()).isTrue();
            assertThat(onlineResponseReleased.await(5, TimeUnit.SECONDS)).as("online processing failure=%s",
                    onlineFailure.get()).isTrue();

            UUID messageId = UUID.fromString(simulatorResult.path("messageId").asText());
            long localSeqNo = simulatorResult.path("localSeqNo").asLong();
            String payloadDigest = simulatorResult.path("payloadDigest").asText();
            Path diagnostics = Path.of(requiredEnvironment("PHASE6_E2E_DIAGNOSTIC_PATH"));
            Files.writeString(diagnostics, topic + System.lineSeparator() + messageId + System.lineSeparator()
                    + consumerGroup, StandardCharsets.UTF_8);
            JsonNode blockedRecovery = runNodeTerminal(temporaryDirectory, tenantId, terminalId, accountId, cardId,
                    tls, tls.port(), true, false, "BLOCKED", "DEGRADED");
            assertThat(blockedRecovery.path("state").asText()).isEqualTo("OFFLINE_QUEUED");
            assertThat(blockedRecovery.path("recoveryState").asText()).isEqualTo("BLOCKED");

            String operationId = tenantId + ":" + terminalId + ":" + messageId;
            String storedPayload = deviceJdbc.queryForObject("SELECT payload_json FROM device_outbox "
                    + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?", String.class,
                    tenantId, terminalId, messageId.toString());
            JsonNode storedEvent = JSON.readTree(storedPayload);
            assertThat(storedEvent.path("localSeqNo").asLong()).isEqualTo(localSeqNo);
            assertThat(storedEvent.path("payloadDigest").asText()).isEqualTo(payloadDigest);
            assertThat(storedEvent.path("payload").path("mode").asText()).isEqualTo("OFFLINE");
            assertThat(storedEvent.path("payload").path("reservationId").asText()).isEqualTo(reservationId.toString());

            DeviceOutboxRelay relay = new DeviceOutboxRelay(deviceOutboxMapper, producer, topic,
                    "unused-access-topic", "unused-verification-topic", "unused-state-topic", "unused-command-topic",
                    10, 10, 10, 10, 20, 100, 100, 100, 100, new SimpleMeterRegistry());
            relay.publishPending();
            assertThat(deviceJdbc.queryForObject("SELECT delivery_status FROM device_outbox "
                    + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?", String.class,
                    tenantId, terminalId, messageId.toString())).isEqualTo("PUBLISHED");
            MessageExt consumed = pullDeviceEvent(consumer, topic, messageId);
            assertThat(consumed).isNotNull();
            assertThat(consumed.getKeys()).isEqualTo(messageId.toString());
            assertThat(consumed.getBody()).isEqualTo(storedPayload.getBytes(StandardCharsets.UTF_8));
            MessageQueue consumedQueue = new MessageQueue(topic, consumed.getBrokerName(), consumed.getQueueId());
            DeviceConsumptionMessageListener listener = new DeviceConsumptionMessageListener(business.handler());
            ConsumeConcurrentlyStatus consumeStatus = listener.consumeMessage(List.of(consumed),
                    new ConsumeConcurrentlyContext(consumedQueue));
            assertThat(consumeStatus).isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);
            consumer.updateConsumeOffset(consumedQueue, consumed.getQueueOffset() + 1);

            awaitOfflineReconciliation(business, operationId);
            assertThat(deviceJdbc.queryForObject("SELECT delivery_status FROM device_outbox "
                    + "WHERE tenant_id = ? AND terminal_id = ? AND message_id = ?", String.class,
                    tenantId, terminalId, messageId.toString())).isEqualTo("PUBLISHED");
            assertThat(business.transactionJdbc().queryForObject("SELECT processing_status FROM device_consumption_inbox "
                    + "WHERE message_id = ?", String.class, messageId.toString())).isEqualTo("PROCESSED");
            assertThat(business.accountJdbc().queryForObject("SELECT COUNT(*) FROM account_operation "
                    + "WHERE operation_id = ?", Integer.class, operationId)).isEqualTo(1);
            assertThat(business.accountJdbc().queryForObject("SELECT COUNT(*) FROM account_journal "
                    + "WHERE operation_id = ?", Integer.class, operationId)).isEqualTo(1);
            assertThat(business.transactionJdbc().queryForObject("SELECT COUNT(*) FROM offline_transaction "
                    + "WHERE operation_id = ? AND state = 'RECONCILED'", Integer.class, operationId)).isEqualTo(1);
            assertThat(business.account().getReservation(reservationId).remainingAmount()).isEqualTo("7.00");
            assertThat(business.account().getBalance(accountId).bookBalance()).isEqualTo("9.00");
            assertThat(business.account().getBalance(accountId).availableBalance()).isEqualTo("2.00");
            assertThat(business.account().getBalance(accountId).reservedBalance()).isEqualTo("7.00");

            JsonNode drainedRecovery = runNodeTerminal(temporaryDirectory, tenantId, terminalId, accountId, cardId,
                    tls, tls.port(), true, false, "DRAINED", "ONLINE");
            assertThat(drainedRecovery.path("state").asText()).isEqualTo("COMPLETED");
            assertThat(drainedRecovery.path("recoveryState").asText()).isEqualTo("DRAINED");

            var reconciliation = new AccountLedgerReconciliationService(
                    new AccountReconciliationMapper(business.accountJdbc())).reconcile();
            assertThat(reconciliation.accountMismatches()).isEmpty();
            assertThat(reconciliation.unbalancedJournalIds()).isEmpty();
            TransactionDebitVO finalStatus = business.query().get(operationId);
            assertThat(finalStatus.state()).isEqualTo("COMPLETED");
        } finally {
            if (consumerStarted) consumer.shutdown();
            if (producerStarted) producer.shutdown();
            cleanupDeviceTenant(tenantId);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PHASE6_CAPACITY_ENABLED", matches = "true")
    void measuresSustainedBrokerToTransactionAndAccountLedgerConsumption() throws Exception {
        int sustainedBatches = 60;
        int overloadBatches = 60;
        int batchSize = 50;
        int overloadBatchSize = 100;
        int consumerThreads = 8;
        int sustainedEventCount = sustainedBatches * batchSize;
        int overloadEventCount = overloadBatches * overloadBatchSize;
        int eventCount = sustainedEventCount + overloadEventCount;
        long batchIntervalNanos = TimeUnit.SECONDS.toNanos(1);
        String namesrvAddress = requiredEnvironment("PHASE6_E2E_NAMESRV_ADDR");
        String topic = "phase6-capacity-consumption-" + UUID.randomUUID().toString().replace("-", "");
        String consumerGroup = "phase6-capacity-consumer-" + UUID.randomUUID().toString().replace("-", "");
        String tenantId = "phase6-capacity-" + UUID.randomUUID().toString().substring(0, 8);
        String terminalId = "terminal-" + UUID.randomUUID().toString().substring(0, 8);
        registerActiveDevice(tenantId, terminalId, TlsHolder.get());
        Phase6BusinessHarness business = createBusinessHarness();
        CapacityAccount account = createCapacityAccount(business.account());

        CountDownLatch completed = new CountDownLatch(eventCount);
        Set<String> completedMessageIds = ConcurrentHashMap.newKeySet();
        List<Long> handlerLatencyNanos = new CopyOnWriteArrayList<>();
        AtomicInteger consumeFailures = new AtomicInteger();
        AtomicInteger peakDeviceConnections = new AtomicInteger();
        AtomicInteger peakTransactionConnections = new AtomicInteger();
        AtomicInteger peakAccountConnections = new AtomicInteger();
        AtomicInteger peakJvmThreads = new AtomicInteger();
        AtomicBoolean loadFinished = new AtomicBoolean();
        HikariDataSource devicePool = (HikariDataSource) deviceJdbc.getDataSource();
        HikariDataSource transactionPool = (HikariDataSource) business.transactionJdbc().getDataSource();
        HikariDataSource accountPool = (HikariDataSource) business.accountJdbc().getDataSource();
        ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor();
        ExecutorService handlerWorkers = Executors.newFixedThreadPool(consumerThreads);
        ExecutorService pullWorker = Executors.newSingleThreadExecutor();
        DefaultMQProducer producer = new DefaultMQProducer("phase6-capacity-producer-" + UUID.randomUUID());
        DefaultMQPullConsumer consumer = new DefaultMQPullConsumer(consumerGroup);
        boolean producerStarted = false;
        boolean consumerStarted = false;
        Future<?> consumerTask = null;

        producer.setNamesrvAddr(namesrvAddress);
        producer.setSendMsgTimeout(3000);
        consumer.setNamesrvAddr(namesrvAddress);
        SimpleMeterRegistry outboxMetrics = new SimpleMeterRegistry();
        DeviceConsumptionMessageListener listener = new DeviceConsumptionMessageListener(business.handler());

        try {
            producer.start();
            producerStarted = true;
            sampler.scheduleAtFixedRate(() -> {
                updatePeak(peakDeviceConnections, devicePool);
                updatePeak(peakTransactionConnections, transactionPool);
                updatePeak(peakAccountConnections, accountPool);
                peakJvmThreads.accumulateAndGet(ManagementFactory.getThreadMXBean().getThreadCount(), Math::max);
            }, 0, 10, TimeUnit.MILLISECONDS);

            DeviceOutboxRelay relay = new DeviceOutboxRelay(deviceOutboxMapper, producer, topic,
                    "unused-access-topic", "unused-verification-topic", "unused-state-topic", "unused-command-topic",
                    batchSize, batchSize, batchSize, batchSize, 20, 100, 100, 100, 100,
                    outboxMetrics);
            Path diagnostics = Path.of(requiredEnvironment("PHASE6_E2E_DIAGNOSTIC_PATH"));
            Files.writeString(diagnostics, topic + System.lineSeparator() + "phase6-capacity-message"
                    + System.lineSeparator() + consumerGroup, StandardCharsets.UTF_8);
            long loadStartedAt = System.nanoTime();
            int maximumOutstanding = 0;
            for (int batch = 0; batch < sustainedBatches; batch++) {
                long batchStartedAt = System.nanoTime();
                List<DeviceOutboxEvent> events = capacityEvents(tenantId, terminalId, account, batch, batchSize);
                deviceOutboxMapper.insertAll(events, Instant.now());
                relay.publishPending();
                if (batch == 0) {
                    consumer.start();
                    consumerStarted = true;
                    consumerTask = pullWorker.submit((Callable<Void>) () -> {
                        consumeCapacityMessages(consumer, topic, eventCount, loadFinished, handlerWorkers, listener,
                                completedMessageIds, handlerLatencyNanos, completed, consumeFailures);
                        return null;
                    });
                }
                int published = (batch + 1) * batchSize;
                maximumOutstanding = Math.max(maximumOutstanding,
                        published - completedMessageIds.size());
                long remainingNanos = batchIntervalNanos - (System.nanoTime() - batchStartedAt);
                if (remainingNanos > 0) TimeUnit.NANOSECONDS.sleep(remainingNanos);
            }
            long sustainedFinishedAt = System.nanoTime();
            int sustainedBacklog = Math.max(0, sustainedEventCount - completedMessageIds.size());
            int sustainedOutboxPending = pendingCapacityOutboxCount(tenantId);
            int sustainedOutboxPublished = publishedCapacityOutboxCount(tenantId);
            long overloadStartedAt = System.nanoTime();
            int maximumOverloadOutstanding = 0;
            for (int batch = 0; batch < overloadBatches; batch++) {
                List<DeviceOutboxEvent> events = capacityEvents(tenantId, terminalId, account,
                        sustainedBatches / 2 + batch, overloadBatchSize);
                deviceOutboxMapper.insertAll(events, Instant.now());
                relay.publishPending();
                int offered = sustainedEventCount + (batch + 1) * overloadBatchSize;
                int outstanding = Math.max(0, offered - completedMessageIds.size());
                maximumOutstanding = Math.max(maximumOutstanding, outstanding);
                maximumOverloadOutstanding = Math.max(maximumOverloadOutstanding, outstanding);
            }
            long overloadFinishedAt = System.nanoTime();
            int overloadBacklog = Math.max(0, eventCount - completedMessageIds.size());
            int overloadOutboxPending = pendingCapacityOutboxCount(tenantId);
            int overloadOutboxPublished = publishedCapacityOutboxCount(tenantId);
            int overloadPublishedToBroker = Math.max(0, overloadOutboxPublished - sustainedOutboxPublished);
            loadFinished.set(true);
            long publishRetryDeadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (pendingCapacityOutboxCount(tenantId) > 0 && System.nanoTime() < publishRetryDeadline) {
                TimeUnit.SECONDS.sleep(1);
                relay.publishPending();
            }
            assertThat(pendingCapacityOutboxCount(tenantId)).as("outbox publish retry backlog").isZero();
            assertThat(consumerTask).isNotNull();
            consumerTask.get(4, TimeUnit.MINUTES);
            assertThat(completed.getCount()).as("broker-to-ledger messages completed").isZero();
            long drainedAt = System.nanoTime();

            int completedInboxCount = business.transactionJdbc().queryForObject(
                    "SELECT COUNT(*) FROM device_consumption_inbox WHERE tenant_id = ? "
                            + "AND terminal_id = ? AND processing_status = 'PROCESSED'",
                    Integer.class, tenantId, terminalId);
            int completedDebitCount = business.transactionJdbc().queryForObject(
                    "SELECT COUNT(*) FROM transaction_debit WHERE operation_id LIKE ? AND state = 'COMPLETED'",
                    Integer.class, tenantId + ":" + terminalId + ":%");
            int journalCount = business.accountJdbc().queryForObject(
                    "SELECT COUNT(*) FROM account_journal WHERE account_id = ? AND operation_type = 'DEBIT'",
                    Integer.class,
                    account.accountId().toString());
            int pendingOutboxCount = deviceJdbc.queryForObject(
                    "SELECT COUNT(*) FROM device_outbox WHERE tenant_id = ? AND delivery_status <> 'PUBLISHED'",
                    Integer.class, tenantId);
            int pendingInboxCount = business.transactionJdbc().queryForObject(
                    "SELECT COUNT(*) FROM device_consumption_inbox WHERE tenant_id = ? "
                            + "AND terminal_id = ? AND processing_status <> 'PROCESSED'",
                    Integer.class, tenantId, terminalId);
            var balance = business.account().getBalance(account.accountId());
            var reconciliation = new AccountLedgerReconciliationService(
                    new AccountReconciliationMapper(business.accountJdbc())).reconcile();

            assertThat(consumeFailures.get()).isZero();
            assertThat(completedMessageIds).hasSize(eventCount);
            assertThat(completedInboxCount).isEqualTo(eventCount);
            assertThat(completedDebitCount).isEqualTo(eventCount);
            assertThat(journalCount).isEqualTo(eventCount);
            assertThat(pendingOutboxCount).isZero();
            assertThat(pendingInboxCount).isZero();
            assertThat(balance.bookBalance()).isEqualTo("1000.00");
            assertThat(balance.availableBalance()).isEqualTo("1000.00");
            assertThat(balance.reservedBalance()).isEqualTo("0.00");
            assertThat(reconciliation.accountMismatches()).isEmpty();
            assertThat(reconciliation.unbalancedJournalIds()).isEmpty();

            long sustainedMillis = TimeUnit.NANOSECONDS.toMillis(sustainedFinishedAt - loadStartedAt);
            long overloadMillis = TimeUnit.NANOSECONDS.toMillis(overloadFinishedAt - overloadStartedAt);
            long drainMillis = TimeUnit.NANOSECONDS.toMillis(drainedAt - overloadFinishedAt);
            long totalMillis = TimeUnit.NANOSECONDS.toMillis(drainedAt - loadStartedAt);
            System.out.printf(Locale.ROOT,
                    "PHASE6_BACKEND_LOAD events=%d sustainedSeconds=%.2f sustainedOfferedPerSecond=%.2f "
                            + "sustainedBacklog=%d sustainedOutboxPending=%d overloadEvents=%d "
                            + "overloadOutboxArrivalPerSecond=%.2f overloadPublishedToBroker=%d "
                            + "overloadBacklog=%d overloadOutboxPending=%d maxOutstanding=%d overloadMaxOutstanding=%d "
                            + "completedPerSecond=%.2f drainMs=%d handlerMsP50/P95/P99/Max=%.3f/%.3f/%.3f/%.3f "
                            + "poolPeakDevice/Transaction/Account=%d/%d/%d jvmPeakThreads=%d pendingOutbox=%d "
                            + "pendingInbox=%d ledgerMismatches=%d unbalancedJournals=%d publishFailures=%d%n",
                    eventCount, sustainedMillis / 1000.0, sustainedEventCount * 1000.0 / sustainedMillis,
                    sustainedBacklog, sustainedOutboxPending, overloadEventCount,
                    overloadEventCount * 1000.0 / overloadMillis, overloadPublishedToBroker,
                    overloadBacklog, overloadOutboxPending, maximumOutstanding, maximumOverloadOutstanding,
                    eventCount * 1000.0 / totalMillis, drainMillis,
                    percentileMillis(handlerLatencyNanos, 0.50),
                    percentileMillis(handlerLatencyNanos, 0.95), percentileMillis(handlerLatencyNanos, 0.99),
                    percentileMillis(handlerLatencyNanos, 1.0), peakDeviceConnections.get(),
                    peakTransactionConnections.get(), peakAccountConnections.get(), peakJvmThreads.get(),
                    pendingOutboxCount, pendingInboxCount, reconciliation.accountMismatches().size(),
                    reconciliation.unbalancedJournalIds().size(),
                    Math.round(outboxMetrics.counter("onecard_device_outbox_publish_failures_total").count()));
        } finally {
            loadFinished.set(true);
            sampler.shutdownNow();
            handlerWorkers.shutdownNow();
            pullWorker.shutdownNow();
            if (consumerStarted) consumer.shutdown();
            if (producerStarted) producer.shutdown();
            cleanupDeviceTenant(tenantId);
        }
    }

    private MessageExt pullDeviceEvent(DefaultMQPullConsumer consumer, String topic, UUID messageId)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            QueryResult result = consumer.queryMessage(topic, messageId.toString(), 32,
                    System.currentTimeMillis() - TimeUnit.SECONDS.toMillis(30), System.currentTimeMillis());
            for (MessageExt message : result.getMessageList()) {
                if (messageId.toString().equals(message.getKeys())) return message;
            }
            Thread.sleep(100);
        }
        return null;
    }

    private Phase6BusinessHarness createBusinessHarness() throws Exception {
        Path root = repositoryRoot();
        HikariDataSource accountDataSource = dataSource("phase6_account_");
        migrate(accountDataSource, root.resolve("services/onecard-account-service/src/main/resources/db/migration"));
        JdbcTemplate accountJdbc = new JdbcTemplate(accountDataSource);
        AccountDomainService account = new AccountDomainService(accountJdbc, new AccountReviewHoldMapper(accountJdbc),
                new DataSourceTransactionManager(accountDataSource), JSON);

        HikariDataSource transactionDataSource = dataSource("phase6_transaction_");
        migrate(transactionDataSource,
                root.resolve("services/onecard-transaction-service/src/main/resources/db/migration"));
        JdbcTemplate transactionJdbc = new JdbcTemplate(transactionDataSource);
        AccountServiceClient transactionAccountClient = Mockito.mock(AccountServiceClient.class);
        when(transactionAccountClient.submitDebitCommand(any())).thenAnswer(invocation -> Result.success(
                account.debitCommand(invocation.getArgument(0), "transaction-service")));
        when(transactionAccountClient.getDebitCommand(anyString())).thenAnswer(invocation -> Result.success(
                account.getDebitCommand(invocation.getArgument(0))));
        when(transactionAccountClient.getOperation(anyString())).thenAnswer(invocation -> Result.success(
                account.getOperation(invocation.getArgument(0))));
        when(transactionAccountClient.getReservation(any())).thenAnswer(invocation -> Result.success(
                account.getReservation(invocation.getArgument(0))));
        when(transactionAccountClient.releaseReservation(any(), any())).thenAnswer(invocation -> Result.success(
                account.releaseReservation(invocation.getArgument(0), invocation.getArgument(1), "transaction-service")));

        TransactionRiskGate risk = Mockito.mock(TransactionRiskGate.class);
        when(risk.evaluate(any())).thenAnswer(invocation -> {
            var request = invocation.<com.onecard.risk.api.dto.EvaluateRiskDTO>getArgument(0);
            return Result.success(new com.onecard.risk.api.dto.RiskDecisionVO(request.operationId(),
                    com.onecard.risk.api.dto.RiskDecision.PASS, "PHASE6_E2E_PASS", 1,
                    request.occurredAt(), true));
        });
        when(risk.confirm(anyString(), any())).thenAnswer(invocation -> {
            String operationId = invocation.getArgument(0);
            var request = invocation.<com.onecard.risk.api.dto.ConfirmRiskDTO>getArgument(1);
            var decision = request.outcome() == com.onecard.risk.api.dto.RiskOutcome.POSTED
                    ? com.onecard.risk.api.dto.RiskDecision.PASS : com.onecard.risk.api.dto.RiskDecision.REJECT;
            String reason = request.outcome() == com.onecard.risk.api.dto.RiskOutcome.POSTED
                    ? "POSTED" : "DOWNSTREAM_FAILED";
            return Result.success(new com.onecard.risk.api.dto.RiskDecisionVO(operationId, decision, reason, 1,
                    Instant.now(), false));
        });

        TransactionDebitService debit = new TransactionDebitService(new TransactionDebitMapper(transactionJdbc),
                risk, transactionAccountClient);
        OfflineReviewService offline = new OfflineReviewService(new OfflineTransactionMapper(transactionJdbc),
                transactionAccountClient, risk, debit);
        DeviceConsumptionEventHandler handler = new DeviceConsumptionEventHandler(JSON,
                new DeviceConsumptionInboxMapper(transactionJdbc), debit, offline);
        return new Phase6BusinessHarness(account, accountJdbc, transactionJdbc, handler,
                new TransactionDebitQueryService(debit, offline));
    }

    private AccountFixture createAccountFixture(AccountDomainService account, String terminalId) {
        String suffix = UUID.randomUUID().toString();
        var created = account.createAccount(new CreateAccountDTO("account-create-" + suffix,
                "phase6-test", "phase6-subject-" + suffix, CurrencyCode.CNY), "phase6-e2e-test");
        var card = account.registerCard(new RegisterCardDTO("card-register-" + suffix, "phase6-test-issuer",
                "opaque-card-token-" + suffix), "phase6-e2e-test");
        account.bindCard(created.accountId(), card.cardId(), new BindCardDTO("card-bind-" + suffix,
                "Phase 6 integration fixture"), "phase6-e2e-test");
        account.credit(new CreditFundsDTO("account-credit-" + suffix, created.accountId(), "10.00",
                CurrencyCode.CNY, "TOP_UP", "phase6-credit-" + suffix), "phase6-e2e-test");
        var reservation = account.createReservation(new CreateReservationDTO("account-reserve-" + suffix,
                created.accountId(), card.cardId(), terminalId, "8.00", CurrencyCode.CNY, 3L,
                Instant.now().plusSeconds(3600)), "phase6-e2e-test");
        return new AccountFixture(created.accountId(), card.cardId(), reservation);
    }

    private CapacityAccount createCapacityAccount(AccountDomainService account) {
        String suffix = UUID.randomUUID().toString();
        var created = account.createAccount(new CreateAccountDTO("capacity-account-create-" + suffix,
                "phase6-capacity", "phase6-capacity-subject-" + suffix, CurrencyCode.CNY), "phase6-capacity-test");
        var card = account.registerCard(new RegisterCardDTO("capacity-card-register-" + suffix,
                "phase6-test-issuer", "opaque-capacity-card-token-" + suffix), "phase6-capacity-test");
        account.bindCard(created.accountId(), card.cardId(), new BindCardDTO("capacity-card-bind-" + suffix,
                "Phase 6 capacity fixture"), "phase6-capacity-test");
        account.credit(new CreditFundsDTO("capacity-account-credit-" + suffix, created.accountId(), "10000.00",
                CurrencyCode.CNY, "TOP_UP", "phase6-capacity-credit-" + suffix), "phase6-capacity-test");
        return new CapacityAccount(created.accountId(), card.cardId());
    }

    private List<DeviceOutboxEvent> capacityEvents(String tenantId, String terminalId, CapacityAccount account,
            int batch, int batchSize) throws Exception {
        Instant now = Instant.now();
        List<DeviceOutboxEvent> events = new ArrayList<>(batchSize);
        for (int index = 0; index < batchSize; index++) {
            long localSeqNo = (long) batch * batchSize + index + 1;
            UUID messageId = UUID.randomUUID();
            var payload = JSON.createObjectNode();
            payload.put("accountId", account.accountId().toString());
            payload.put("cardId", account.cardId().toString());
            payload.put("amount", "1.00");
            payload.put("currency", "CNY");
            payload.put("sourceRef", messageId.toString());
            payload.put("mode", "ONLINE");
            String payloadDigest = DeviceConsumptionDigest.calculate(payload, JSON);
            var message = JSON.createObjectNode();
            message.put("tenantId", tenantId);
            message.put("terminalId", terminalId);
            message.put("messageId", messageId.toString());
            message.put("schemaVersion", 1);
            message.put("localSeqNo", localSeqNo);
            message.put("payloadDigest", payloadDigest);
            message.put("issuedAt", now.toString());
            message.put("occurredAt", now.toString());
            message.put("eventType", DeviceEventType.CONSUMPTION.name());
            message.set("payload", payload);
            events.add(new DeviceOutboxEvent(UUID.randomUUID(), tenantId, terminalId, messageId, localSeqNo,
                    DeviceEventType.CONSUMPTION, 1, JSON.writeValueAsString(message), now));
        }
        return events;
    }

    private void consumeCapacityMessages(DefaultMQPullConsumer consumer, String topic, int eventCount,
            AtomicBoolean loadFinished, ExecutorService handlerWorkers, DeviceConsumptionMessageListener listener,
            Set<String> completedMessageIds, List<Long> handlerLatencyNanos, CountDownLatch completed,
            AtomicInteger consumeFailures) throws Exception {
        Set<MessageQueue> queues = consumer.fetchSubscribeMessageQueues(topic);
        if (queues.isEmpty()) throw new IllegalStateException("Capacity topic has no broker queues");
        Map<MessageQueue, Long> offsets = new HashMap<>();
        for (MessageQueue queue : queues) {
            long offset = consumer.fetchConsumeOffset(queue, true);
            offsets.put(queue, Math.max(offset, 0));
        }

        while (!loadFinished.get() || completedMessageIds.size() < eventCount) {
            boolean foundMessages = false;
            for (MessageQueue queue : queues) {
                long offset = offsets.get(queue);
                PullResult result = consumer.pull(queue, "*", offset, 32);
                if (result.getPullStatus() == PullStatus.FOUND) {
                    List<Future<?>> handlers = new ArrayList<>();
                    for (MessageExt message : result.getMsgFoundList()) {
                        handlers.add(handlerWorkers.submit(() -> {
                            long startedAt = System.nanoTime();
                            ConsumeConcurrentlyStatus status = listener.consumeMessage(List.of(message),
                                    new ConsumeConcurrentlyContext(queue));
                            if (status != ConsumeConcurrentlyStatus.CONSUME_SUCCESS) {
                                consumeFailures.incrementAndGet();
                                throw new IllegalStateException("Capacity message handler requested a retry");
                            }
                            if (completedMessageIds.add(message.getKeys())) {
                                handlerLatencyNanos.add(System.nanoTime() - startedAt);
                                completed.countDown();
                            }
                        }));
                    }
                    for (Future<?> handler : handlers) handler.get();
                    offsets.put(queue, result.getNextBeginOffset());
                    consumer.updateConsumeOffset(queue, result.getNextBeginOffset());
                    foundMessages = true;
                } else if (result.getPullStatus() == PullStatus.OFFSET_ILLEGAL) {
                    offsets.put(queue, result.getNextBeginOffset());
                    consumer.updateConsumeOffset(queue, result.getNextBeginOffset());
                }
            }
            if (!foundMessages) Thread.sleep(10);
        }
    }

    private static void updatePeak(AtomicInteger peak, HikariDataSource dataSource) {
        var pool = dataSource.getHikariPoolMXBean();
        if (pool != null) peak.accumulateAndGet(pool.getActiveConnections(), Math::max);
    }

    private static double percentileMillis(List<Long> samples, double percentile) {
        long[] sorted = samples.stream().mapToLong(Long::longValue).toArray();
        Arrays.sort(sorted);
        int index = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil(sorted.length * percentile) - 1));
        return sorted[index] / 1_000_000.0;
    }

    private void registerActiveDevice(String tenantId, String terminalId, Phase6TlsMaterial tls) throws Exception {
        var certificate = tls.deviceX509Certificate();
        String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(certificate.getEncoded()));
        String serialNumber = certificate.getSerialNumber().toString(16);
        Instant now = Instant.now();
        deviceJdbc.update("INSERT INTO device_registry (tenant_id, terminal_id, device_type, protocol, "
                        + "certificate_fingerprint, certificate_serial_number, certificate_not_after, status, "
                        + "create_time, update_time) VALUES (?, ?, 'CONSUMPTION', 'HTTP_JSON', ?, ?, ?, 'ACTIVE', ?, ?)",
                tenantId, terminalId, fingerprint, serialNumber,
                java.sql.Timestamp.from(certificate.getNotAfter().toInstant()), java.sql.Timestamp.from(now),
                java.sql.Timestamp.from(now));
        deviceJdbc.update("INSERT INTO device_certificate (certificate_fingerprint, tenant_id, terminal_id, "
                        + "certificate_serial_number, certificate_not_after, lifecycle_status, create_time, update_time) "
                        + "VALUES (?, ?, ?, ?, ?, 'CURRENT', ?, ?)", fingerprint, tenantId, terminalId,
                serialNumber, java.sql.Timestamp.from(certificate.getNotAfter().toInstant()),
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
    }

    private JsonNode runNodeTerminal(Path temporaryDirectory, String tenantId, String terminalId, UUID accountId,
            UUID cardId, Phase6TlsMaterial tls, int tlsPort, boolean recoveryOnly, boolean skipDrain,
            String expectedRecoveryState, String expectedMode) throws Exception {
        Path root = repositoryRoot();
        Path script = root.resolve("terminals/onecard-terminal-common/test/phase6-device-http-transport-e2e.mjs");
        Path output = temporaryDirectory.resolve("phase6-device-http-e2e.log");
        Path ledger = temporaryDirectory.resolve("phase6-terminal.wal");
        String nodeBinary = System.getenv().getOrDefault("NODE_BINARY", "node");
        ProcessBuilder processBuilder = new ProcessBuilder(nodeBinary, script.toString())
                .directory(root.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
        var environment = processBuilder.environment();
        environment.put("PHASE6_LEDGER_PATH", ledger.toString());
        environment.put("ONECARD_DEVICE_BASE_URL", "https://localhost:" + tlsPort);
        environment.put("ONECARD_TENANT_ID", tenantId);
        environment.put("ONECARD_TERMINAL_ID", terminalId);
        environment.put("ONECARD_ACCOUNT_ID", accountId.toString());
        environment.put("ONECARD_CARD_ID", cardId.toString());
        environment.put("ONECARD_DEVICE_CERTIFICATE", tls.deviceCertificate().toString());
        environment.put("ONECARD_DEVICE_PRIVATE_KEY", tls.devicePrivateKeyPem().toString());
        environment.put("ONECARD_SERVER_CA", tls.serverCertificate().toString());
        environment.put("PHASE6_HTTP_TIMEOUT_MS", "5000");
        environment.put("PHASE6_RESPONSE_TIMEOUT_MS", "1500");
        environment.put("PHASE6_BATCH_SIZE", "2");
        environment.put("PHASE6_MAX_OFFLINE_TRANSACTIONS", "10");
        environment.put("PHASE6_RECOVERY_POLL_INTERVAL_MS", "1");
        environment.put("PHASE6_E2E_RECOVERY_ONLY", Boolean.toString(recoveryOnly));
        environment.put("PHASE6_E2E_SKIP_DRAIN", Boolean.toString(skipDrain));
        if (expectedRecoveryState != null) environment.put("PHASE6_E2E_EXPECT_STATE", expectedRecoveryState);
        if (expectedMode != null) environment.put("PHASE6_E2E_EXPECT_MODE", expectedMode);

        Process process = processBuilder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Phase 6 Node HTTP adapter did not finish within 30 seconds");
        }
        String result = Files.readString(output, StandardCharsets.UTF_8).strip();
        assertThat(process.exitValue()).as(result).isZero();
        return JSON.readTree(result);
    }

    private void awaitOfflineReconciliation(Phase6BusinessHarness business, String operationId) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            var offline = business.query().get(operationId);
            if ("COMPLETED".equals(offline.state())) {
                Integer reconciled = business.transactionJdbc().queryForObject("SELECT COUNT(*) FROM offline_transaction "
                        + "WHERE operation_id = ? AND state = 'RECONCILED'", Integer.class, operationId);
                if (reconciled != null && reconciled == 1) return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Offline reservation reconciliation did not reach RECONCILED");
    }

    private void cleanupDeviceTenant(String tenantId) {
        for (String table : List.of("device_outbox", "device_offline_policy", "device_online_debit_intent",
                "device_inbox", "device_message_identity", "device_message_sequence", "device_event_sequence",
                "device_nonce", "device_certificate", "device_registry")) {
            deviceJdbc.update("DELETE FROM " + table + " WHERE tenant_id = ?", tenantId);
        }
    }

    private int pendingCapacityOutboxCount(String tenantId) {
        return deviceJdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id = ? "
                + "AND delivery_status = 'PENDING'", Integer.class, tenantId);
    }

    private int publishedCapacityOutboxCount(String tenantId) {
        return deviceJdbc.queryForObject("SELECT COUNT(*) FROM device_outbox WHERE tenant_id = ? "
                + "AND delivery_status = 'PUBLISHED'", Integer.class, tenantId);
    }

    private HikariDataSource dataSource(String prefix) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl("jdbc:h2:mem:" + prefix + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=TRUE");
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        dataSource.setMinimumIdle(1);
        dataSource.setMaximumPoolSize(4);
        businessDataSources.add(dataSource);
        return dataSource;
    }

    private static void migrate(DataSource dataSource, Path migrationDirectory) {
        Flyway.configure().dataSource(dataSource).locations("filesystem:" + migrationDirectory.toAbsolutePath()
                .toString().replace("\\", "/")).schemas("PUBLIC").defaultSchema("PUBLIC").load().migrate();
    }

    private static Path repositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (current != null && !Files.isRegularFile(current.resolve("mvnw.cmd"))) current = current.getParent();
        if (current == null) throw new IllegalStateException("Unable to find the repository root for Phase 6 E2E");
        return current;
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required for Phase 6 E2E");
        return value;
    }

    private static final class TlsHolder {
        private static final Phase6TlsMaterial MATERIAL = create();

        private static Phase6TlsMaterial get() {
            return MATERIAL;
        }

        private static Phase6TlsMaterial create() {
            try {
                return Phase6TlsMaterial.create();
            } catch (Exception exception) {
                throw new IllegalStateException("Unable to prepare temporary Phase 6 TLS material", exception);
            }
        }
    }

    private record AccountFixture(UUID accountId, UUID cardId, ReservationVO reservation) {
    }

    private record CapacityAccount(UUID accountId, UUID cardId) {
    }

    private record Phase6BusinessHarness(AccountDomainService account, JdbcTemplate accountJdbc,
            JdbcTemplate transactionJdbc, DeviceConsumptionEventHandler handler,
            TransactionDebitQueryService query) {
    }
}
