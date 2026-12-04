package com.onecard.device.service;

import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceHeartbeatMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceConnectionTimeoutServiceMetricsTest {

    private static final Instant NOW = Instant.parse("2026-11-30T04:00:00Z");

    @Mock
    private DeviceHeartbeatMapper heartbeatMapper;

    @Mock
    private DeviceAuditMapper auditMapper;

    @Mock
    private DeviceSignalOutboxWriter signalOutboxWriter;

    @Test
    void incrementsTimeoutMetricByNumberOfAuditedConnections() {
        List<DeviceConnectionRecord> expiredConnections = List.of(
                connection("terminal-a"), connection("terminal-b"));
        when(heartbeatMapper.findExpiredConnections(NOW.minusSeconds(90), 10)).thenReturn(expiredConnections);
        when(heartbeatMapper.markOfflineAudited(expiredConnections, NOW)).thenReturn(expiredConnections);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        DeviceConnectionTimeoutService service = new DeviceConnectionTimeoutService(heartbeatMapper, auditMapper,
                meterRegistry, Clock.fixed(NOW, ZoneOffset.UTC), 90, 10, signalOutboxWriter);

        service.recordExpiredConnections();

        assertThat(meterRegistry.counter("onecard_device_connection_timeouts_total").count()).isEqualTo(2);
        verify(auditMapper).appendConnectionTimeouts(expiredConnections, NOW);
        verify(signalOutboxWriter).connectionsOffline(expiredConnections, NOW);
    }

    private static DeviceConnectionRecord connection(String terminalId) {
        return new DeviceConnectionRecord("school-a", terminalId, UUID.randomUUID(), 1,
                "HTTP_JSON_V1", "firmware-1", NOW.minusSeconds(120));
    }
}
