package com.onecard.device.service;

import com.onecard.device.mapper.DeviceCommandMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class DeviceCommandLifecycleServiceTest {

    @Test
    void expiresDueCommandsUsingTheConfiguredClock() {
        DeviceCommandMapper mapper = mock(DeviceCommandMapper.class);
        Instant now = Instant.parse("2026-11-30T00:00:00Z");
        DeviceCommandLifecycleService service = new DeviceCommandLifecycleService(mapper,
                Clock.fixed(now, ZoneOffset.UTC));

        service.expireDueCommands();

        verify(mapper).expireDue(now);
        verify(mapper).recoverExpiredDeliveries(now, DeviceCommandDeliveryPolicy.MAX_ATTEMPTS,
                DeviceCommandDeliveryPolicy.retryTimes(now));
    }
}
