package com.onecard.access.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "onecard.access.snapshot.delivery.enabled", havingValue = "true")
public class ScheduledAccessSnapshotDeliveryWorker {

    private final AccessSnapshotDeliveryCoordinator coordinator;

    public ScheduledAccessSnapshotDeliveryWorker(AccessSnapshotDeliveryCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    @Scheduled(fixedDelayString = "${onecard.access.snapshot.delivery.poll-delay-ms:5000}")
    public void deliverAndPoll() {
        coordinator.processBatch(100);
    }
}
