package com.onecard.device.service;

import com.onecard.device.mapper.DeviceCommandMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

public class DeviceCommandLifecycleService {

    private final DeviceCommandMapper commandMapper;
    private final Clock clock;

    public DeviceCommandLifecycleService(DeviceCommandMapper commandMapper, Clock clock) {
        this.commandMapper = commandMapper;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${onecard.device.command.lifecycle.poll-delay-ms:1000}")
    @Transactional
    public void expireDueCommands() {
        Instant now = clock.instant();
        commandMapper.expireDue(now);
        commandMapper.recoverExpiredDeliveries(now, DeviceCommandDeliveryPolicy.MAX_ATTEMPTS,
                DeviceCommandDeliveryPolicy.retryTimes(now));
    }
}
