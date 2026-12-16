package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.api.dto.NotificationEventType;
import com.onecard.notification.config.NotificationMetrics;
import com.onecard.notification.dto.NotificationTemplateDTO;
import com.onecard.notification.mapper.NotificationDeliveryMapper;
import com.onecard.notification.mapper.NotificationEventInboxMapper;
import com.onecard.notification.mapper.NotificationPreferenceMapper;
import com.onecard.notification.mapper.NotificationTemplateMapper;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import tools.jackson.databind.json.JsonMapper;

class NotificationDeliveryWorkloadBaselineTest {
    private static final int WARMUP_EVENTS = 100;
    private static final int MEASURED_EVENTS = 1000;
    private static final int WORKER_COUNT = 16;

    @Test
    void reportsConcurrentFakeProviderQueueDrainBaseline() throws Exception {
        HikariConfig poolConfig = new HikariConfig();
        poolConfig.setJdbcUrl("jdbc:h2:mem:notification_workload_" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        poolConfig.setUsername("sa");
        poolConfig.setPassword("");
        poolConfig.setMaximumPoolSize(WORKER_COUNT);
        poolConfig.setMinimumIdle(WORKER_COUNT);
        try (HikariDataSource dataSource = new HikariDataSource(poolConfig)) {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            JsonMapper json = JsonMapper.builder().build();
            Clock clock = Clock.systemUTC();
            NotificationTemplateService templates = new NotificationTemplateService(
                    new NotificationTemplateMapper(jdbc, json), json, clock);
            NotificationEventInboxService inbox = new NotificationEventInboxService(
                    new NotificationEventInboxMapper(jdbc), json, clock);
            templates.create(new NotificationTemplateDTO("consumption.receipt", 1, NotificationChannel.SMS,
                    "zh-CN", "状态：{{status}}", Set.of("status"), "workload-test"));
            templates.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "workload-test");
            for (int index = 0; index < WARMUP_EVENTS + MEASURED_EVENTS; index++) {
                inbox.accept(event(json, index));
            }
            NotificationProviderRegistry providers = new NotificationProviderRegistry(List.of(
                    new FakeNotificationProvider(NotificationChannel.SMS, FakeNotificationProvider.Outcome.SUCCESS)));
            PrometheusMeterRegistry meterRegistry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
            NotificationMetrics metrics = new NotificationMetrics(meterRegistry);
            NotificationDeliveryProcessor processor = new NotificationDeliveryProcessor(
                    new NotificationDeliveryMapper(jdbc, json),
                    new NotificationPreferenceService(new NotificationPreferenceMapper(jdbc), clock), templates,
                    providers, new NotificationRetryPolicy(3, Duration.ofMinutes(30)), clock, metrics);
            for (int index = 0; index < WARMUP_EVENTS; index++) {
                assertThat(processor.processNext()).isTrue();
            }

            var operatingSystem = (com.sun.management.OperatingSystemMXBean)
                    ManagementFactory.getOperatingSystemMXBean();
            long cpuBefore = operatingSystem.getProcessCpuTime();
            long gcCollectionsBefore = gcCollections();
            long gcTimeBefore = gcTimeMillis();
            long usedMemoryBefore = usedMemoryBytes();
            long start = System.nanoTime();
            ConcurrentLinkedQueue<Long> durations = new ConcurrentLinkedQueue<>();
            AtomicInteger sent = new AtomicInteger();
            try (var workers = Executors.newFixedThreadPool(WORKER_COUNT)) {
                CountDownLatch ready = new CountDownLatch(WORKER_COUNT);
                CountDownLatch startGate = new CountDownLatch(1);
                List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
                for (int worker = 0; worker < WORKER_COUNT; worker++) {
                    futures.add(workers.submit(() -> drain(processor, ready, startGate, durations, sent)));
                }
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                startGate.countDown();
                for (var future : futures) future.get(30, TimeUnit.SECONDS);
            }
            long elapsed = System.nanoTime() - start;
            long cpuAfter = operatingSystem.getProcessCpuTime();
            long gcCollectionsAfter = gcCollections();
            long gcTimeAfter = gcTimeMillis();
            long usedMemoryAfter = usedMemoryBytes();
            List<Long> sortedDurations = durations.stream().sorted(Comparator.naturalOrder()).toList();
            int failed = jdbc.queryForObject("SELECT COUNT(*) FROM notification_delivery "
                    + "WHERE delivery_status IN ('FAILED', 'MANUAL_REVIEW')", Integer.class);
            int pending = jdbc.queryForObject("SELECT COUNT(*) FROM notification_delivery "
                    + "WHERE delivery_status IN ('PENDING', 'RETRY_WAITING', 'RATE_LIMITED', 'SENDING')", Integer.class);
            long totalSeconds = elapsed / 1_000_000_000L;
            String result = "PHASE9_NOTIFICATION_WORKLOAD_BASELINE={\"os\":\"" + System.getProperty("os.name")
                    + "\",\"java\":\"" + System.getProperty("java.version") + "\",\"processors\":"
                    + Runtime.getRuntime().availableProcessors() + ",\"max_heap_bytes\":"
                    + Runtime.getRuntime().maxMemory() + ",\"workers\":" + WORKER_COUNT
                    + ",\"hikari_max_pool\":" + poolConfig.getMaximumPoolSize() + ",\"warmup_events\":"
                    + WARMUP_EVENTS + ",\"measured_events\":" + MEASURED_EVENTS + ",\"sent\":" + sent.get()
                    + ",\"elapsed_ms\":" + TimeUnit.NANOSECONDS.toMillis(elapsed) + ",\"throughput_per_second\":"
                    + String.format(java.util.Locale.ROOT, "%.2f", MEASURED_EVENTS / (elapsed / 1_000_000_000.0))
                    + ",\"process_next_latency_ms\":{\"p50\":" + percentile(sortedDurations, 0.50)
                    + ",\"p95\":" + percentile(sortedDurations, 0.95) + ",\"p99\":"
                    + percentile(sortedDurations, 0.99) + "},\"failures\":" + failed + ",\"timeouts\":0"
                    + ",\"cpu_time_ms\":" + TimeUnit.NANOSECONDS.toMillis(Math.max(0, cpuAfter - cpuBefore))
                    + ",\"gc_collections\":" + Math.max(0, gcCollectionsAfter - gcCollectionsBefore)
                    + ",\"gc_time_ms\":" + Math.max(0, gcTimeAfter - gcTimeBefore)
                    + ",\"used_heap_delta_bytes\":" + (usedMemoryAfter - usedMemoryBefore)
                    + ",\"hikari_active_after\":" + dataSource.getHikariPoolMXBean().getActiveConnections()
                    + ",\"hikari_idle_after\":" + dataSource.getHikariPoolMXBean().getIdleConnections()
                    + ",\"backlog_after\":" + pending + "}";
            System.out.println(result);

            assertThat(sent).hasValue(MEASURED_EVENTS);
            assertThat(sortedDurations).hasSize(MEASURED_EVENTS);
            assertThat(failed).isZero();
            assertThat(pending).isZero();
            assertThat(dataSource.getHikariPoolMXBean().getActiveConnections()).isZero();
        }
    }

    private static void drain(NotificationDeliveryProcessor processor, CountDownLatch ready, CountDownLatch startGate,
            ConcurrentLinkedQueue<Long> durations, AtomicInteger sent) {
        ready.countDown();
        try {
            startGate.await();
            int idlePolls = 0;
            while (idlePolls < 100) {
                long start = System.nanoTime();
                if (processor.processNext()) {
                    durations.add(System.nanoTime() - start);
                    sent.incrementAndGet();
                    idlePolls = 0;
                } else {
                    idlePolls++;
                    Thread.yield();
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Notification workload worker interrupted", interrupted);
        }
    }

    private static NotificationEventDTO event(JsonMapper json, int index) {
        String aggregateId = "workload-" + index;
        NotificationEventDTO event = new NotificationEventDTO("event-" + index, 1,
                NotificationEventType.CONSUMPTION_RECEIPT, "tenant-workload", "CONSUMPTION", aggregateId, 1,
                Instant.now(), "workload-trace", "opaque-recipient", "consumption.receipt",
                List.of(NotificationChannel.SMS), json.createObjectNode().put("status", "COMPLETED"), "pending");
        return new NotificationEventDTO(event.eventId(), event.schemaVersion(), event.eventType(), event.tenantId(),
                event.aggregateType(), event.aggregateId(), event.aggregateVersion(), event.occurredAt(), event.traceId(),
                event.recipientRef(), event.templateCode(), event.channels(), event.payload(),
                NotificationEventDigest.calculate(event, json));
    }

    private static long percentile(List<Long> sortedDurations, double percentile) {
        int index = (int) Math.ceil(percentile * sortedDurations.size()) - 1;
        return TimeUnit.NANOSECONDS.toMillis(sortedDurations.get(Math.max(0, index)));
    }

    private static long gcCollections() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(GarbageCollectorMXBean::getCollectionCount)
                .filter(count -> count > 0).sum();
    }

    private static long gcTimeMillis() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(GarbageCollectorMXBean::getCollectionTime)
                .filter(time -> time > 0).sum();
    }

    private static long usedMemoryBytes() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
