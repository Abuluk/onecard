package com.onecard.access;

import com.onecard.access.dto.AccessAuditEventQuery;
import com.onecard.access.mapper.AccessOverviewMapper;
import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.access.mapper.DeviceEventInboxMapper;
import com.onecard.access.service.AccessSecurityAuditEventService;
import com.onecard.access.service.DeviceEventInboxService;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.api.dto.DoorAccessAuditEventDTO;
import com.onecard.device.api.dto.DoorAccessAuditEventType;
import com.onecard.device.api.dto.DoorAccessAuditOutcome;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Explicit local integration test. Requires a configured openGauss test database and leaves its events in place. */
class StandaloneAccessAuditConcurrencyIT {

    private static final int EVENTS_PER_OUTCOME = 12;
    private static final int EVENT_COUNT = EVENTS_PER_OUTCOME * 2;
    private static final String TENANT_ID = "default";
    private static final String TERMINAL_ID = "sim-access-controller-01";
    private static final String DOOR_ID = "teaching-building-east-door";

    @Test
    @EnabledIfSystemProperty(named = "onecard.access.standalone.it", matches = "true")
    void concurrentlyPersistsPassageDecisionsAndUpdatesAuditQueries() throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        DriverManagerDataSource dataSource = dataSource();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        JsonMapper jsonMapper = JsonMapper.builder().build();
        AccessSecurityAuditEventMapper auditMapper = new AccessSecurityAuditEventMapper(jdbc);
        AccessSecurityAuditEventService auditService = new AccessSecurityAuditEventService(auditMapper);
        ValidatorFactory validatorFactory = Validation.buildDefaultValidatorFactory();
        DeviceEventInboxService inboxService = new DeviceEventInboxService(new DeviceEventInboxMapper(jdbc),
                auditService, jsonMapper, validatorFactory.getValidator(),
                java.time.Clock.systemUTC());
        TransactionTemplate transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        Instant from = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant to = from.plusSeconds(60);
        long acceptedBefore = new AccessOverviewMapper(jdbc).countEvents(TENANT_ID, "ACCEPTED", from, to);
        long deniedBefore = new AccessOverviewMapper(jdbc).countEvents(TENANT_ID, "REJECTED", from, to);
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        long sequenceStart = Math.multiplyExact(System.currentTimeMillis(), 1000L);
        CountDownLatch start = new CountDownLatch(1);
        List<CallableEvent> requests = requests(jsonMapper, issuedAt, sequenceStart);

        try (var executor = Executors.newFixedThreadPool(8)) {
            List<Future<DeviceEventInboxService.Receipt>> results = new ArrayList<>();
            for (CallableEvent request : requests) {
                results.add(executor.submit(() -> {
                    start.await();
                    return transactions.execute(status -> inboxService.accept(request.body(), DeviceEventType.ACCESS));
                }));
            }
            start.countDown();
            for (Future<DeviceEventInboxService.Receipt> result : results) {
                assertThat(result.get()).isEqualTo(DeviceEventInboxService.Receipt.ACCEPTED);
            }
        }

        AccessOverviewMapper overviewMapper = new AccessOverviewMapper(jdbc);
        assertThat(overviewMapper.countEvents(TENANT_ID, "ACCEPTED", from, to) - acceptedBefore)
                .isEqualTo(EVENTS_PER_OUTCOME);
        assertThat(overviewMapper.countEvents(TENANT_ID, "REJECTED", from, to) - deniedBefore)
                .isEqualTo(EVENTS_PER_OUTCOME);

        AccessAuditEventQuery query = new AccessAuditEventQuery(null, from, to, DOOR_ID, null, null, 0, EVENT_COUNT);
        var page = auditService.search(TENANT_ID, query);
        assertThat(page.total()).isEqualTo(EVENT_COUNT);
        assertThat(page.events()).hasSize(EVENT_COUNT);
        assertThat(page.events()).extracting(event -> event.doorId()).containsOnly(DOOR_ID);
    }

    private static DriverManagerDataSource dataSource() {
        String url = requiredEnvironment("ONECARD_ACCESS_IT_DB_URL");
        String username = requiredEnvironment("ONECARD_ACCESS_IT_DB_USERNAME");
        String password = requiredEnvironment("ONECARD_ACCESS_IT_DB_PASSWORD");
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        return dataSource;
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be configured to run this local integration test");
        }
        return value;
    }

    private static List<CallableEvent> requests(JsonMapper mapper, Instant issuedAt, long sequenceStart) {
        List<CallableEvent> requests = new ArrayList<>();
        for (int index = 0; index < EVENT_COUNT; index++) {
            DoorAccessAuditOutcome outcome = index < EVENTS_PER_OUTCOME
                    ? DoorAccessAuditOutcome.ACCEPTED : DoorAccessAuditOutcome.REJECTED;
            String subjectRef = "local-test-person-001";
            DoorAccessAuditEventDTO auditEvent = new DoorAccessAuditEventDTO(1, UUID.randomUUID(),
                    DoorAccessAuditEventType.PASSAGE_DECISION, outcome, DOOR_ID, "teaching-building-1", "local-test-user",
                    subjectRef, null, outcome == DoorAccessAuditOutcome.REJECTED ? "LOCAL_PARALLEL_TEST_REJECTED" : null,
                    null, null);
            ObjectNode payload = mapper.valueToTree(auditEvent);
            String payloadDigest = sha256(canonicalJson(mapper, payload));
            DeviceEventDTO event = new DeviceEventDTO(TENANT_ID, TERMINAL_ID, UUID.randomUUID(), 1,
                    sequenceStart + index, payloadDigest, issuedAt, issuedAt, DeviceEventType.ACCESS, payload);
            try {
                requests.add(new CallableEvent(mapper.writeValueAsBytes(event)));
            } catch (Exception exception) {
                throw new IllegalStateException("Access test event could not be serialized", exception);
            }
        }
        return List.copyOf(requests);
    }

    private static String canonicalJson(JsonMapper mapper, JsonNode value) {
        try {
            return mapper.writeValueAsString(canonicalize(mapper, value));
        } catch (Exception exception) {
            throw new IllegalStateException("Access test payload could not be canonicalized", exception);
        }
    }

    private static JsonNode canonicalize(JsonMapper mapper, JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = mapper.createObjectNode();
            value.properties().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(field -> sorted.set(field.getKey(), canonicalize(mapper, field.getValue())));
            return sorted;
        }
        if (value.isArray()) {
            ArrayNode items = mapper.createArrayNode();
            value.forEach(item -> items.add(canonicalize(mapper, item)));
            return items;
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Access test digest could not be computed", exception);
        }
    }

    private record CallableEvent(byte[] body) {
    }
}
