package com.onecard.device.service;

import com.onecard.device.mapper.DeviceCommandMapper;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;

public class DeviceCommandLifecycleService {

    private final DeviceCommandMapper commandMapper;
    private final Clock clock;

    public DeviceCommandLifecycleService(DeviceCommandMapper commandMapper, Clock clock) {
        this.commandMapper = commandMapper;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${onecard.device.command.lifecycle.poll-delay-ms:1000}")
    public void expireDueCommands() {
        commandMapper.expireDue(clock.instant());
    }
}
