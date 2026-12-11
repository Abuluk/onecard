package com.onecard.access.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "onecard.access.signing-key-rotation.enabled", havingValue = "true")
public class ScheduledAccessSigningKeyRotationWorker {

    private final AccessSigningKeyRotationService rotationService;

    public ScheduledAccessSigningKeyRotationWorker(AccessSigningKeyRotationService rotationService) {
        this.rotationService = rotationService;
    }

    @Scheduled(fixedDelayString = "${onecard.access.signing-key-rotation.poll-delay-ms:5000}")
    public void processRotations() {
        rotationService.processBatch(25);
    }
}
