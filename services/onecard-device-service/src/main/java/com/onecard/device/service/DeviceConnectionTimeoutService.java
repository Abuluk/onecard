package com.onecard.device.service;

import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceHeartbeatMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@ConditionalOnProperty(name = {"spring.flyway.enabled", "onecard.device.connection.monitor.enabled"},
        havingValue = "true")
public class DeviceConnectionTimeoutService {

    private final DeviceHeartbeatMapper heartbeatMapper;
    private final DeviceAuditMapper auditMapper;
    private final Clock clock;
    private final long onlineTimeoutSeconds;
    private final int batchSize;
    private final Counter timeoutCounter;
    private final DeviceSignalOutboxWriter signalOutboxWriter;

    public DeviceConnectionTimeoutService(DeviceHeartbeatMapper heartbeatMapper, DeviceAuditMapper auditMapper,
            MeterRegistry meterRegistry, Clock clock,
            @Value("${onecard.device.connection.online-timeout-seconds:90}") long onlineTimeoutSeconds,
            @Value("${onecard.device.connection.monitor.batch-size:100}") int batchSize,
            DeviceSignalOutboxWriter signalOutboxWriter) {
        if (onlineTimeoutSeconds < 5 || onlineTimeoutSeconds > 600) {
            throw new IllegalArgumentException("Device online timeout must be between 5 and 600 seconds");
        }
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException("Device connection monitor batch size must be between 1 and 1000");
        }
        this.heartbeatMapper = heartbeatMapper;
        this.auditMapper = auditMapper;
        this.clock = clock;
        this.onlineTimeoutSeconds = onlineTimeoutSeconds;
        this.batchSize = batchSize;
        this.timeoutCounter = meterRegistry.counter("onecard_device_connection_timeouts_total");
        this.signalOutboxWriter = signalOutboxWriter;
    }

    @Scheduled(fixedDelayString = "${onecard.device.connection.monitor.poll-delay-ms:5000}")
    @Transactional
    public void recordExpiredConnections() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant cutoff = now.minusSeconds(onlineTimeoutSeconds);
        List<DeviceConnectionRecord> candidates = heartbeatMapper.findExpiredConnections(cutoff, batchSize);
        if (candidates.isEmpty()) return;

        List<DeviceConnectionRecord> marked = heartbeatMapper.markOfflineAudited(candidates, now);
        if (marked.isEmpty()) return;
        auditMapper.appendConnectionTimeouts(marked, now);
        signalOutboxWriter.connectionsOffline(marked, now);
        timeoutCounter.increment(marked.size());
    }
}
