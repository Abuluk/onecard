package com.onecard.transaction.service;

import com.onecard.transaction.mapper.OfflineTransactionMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.scheduling.annotation.Scheduled;

public class OfflineRecoveryService {
    private final OfflineTransactionMapper mapper;
    private final OfflineReviewService review;
    private final Clock clock;

    public OfflineRecoveryService(OfflineTransactionMapper mapper, OfflineReviewService review) {
        this.mapper = mapper;
        this.review = review;
        this.clock = Clock.systemUTC();
    }

    @Scheduled(fixedDelayString = "${onecard.transaction.recovery.poll-delay-ms:100}")
    public void recoverNext() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String operationId = mapper.nextRecovery(now);
        if (operationId == null) return;
        Instant leaseUntil = now.plusSeconds(30);
        if (!mapper.claimRecovery(operationId, now, leaseUntil)) return;
        try {
            review.advance(operationId);
        } finally {
            mapper.completeRecovery(operationId, leaseUntil, clock.instant().truncatedTo(ChronoUnit.MICROS).plusSeconds(5));
        }
    }
}
