package com.onecard.payment.service;

import com.onecard.payment.mapper.PaymentCreditMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Executor;
import org.springframework.scheduling.annotation.Scheduled;

public class PaymentCreditRecoveryService {
    private static final int RECOVERY_BATCH = 128;
    private final PaymentCreditMapper mapper;
    private final PaymentCreditService creditService;
    private final Clock clock;
    private final Executor executor;

    public PaymentCreditRecoveryService(PaymentCreditMapper mapper, PaymentCreditService creditService,
            Clock clock, Executor executor) {
        this.mapper = mapper;
        this.creditService = creditService;
        this.clock = clock;
        this.executor = executor;
    }

    @Scheduled(fixedDelayString = "${onecard.payment.recovery.poll-delay-ms:100}")
    public void recoverNext() {
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        for (String operationId : mapper.nextRecoveryBatch(now, RECOVERY_BATCH)) {
            var leaseUntil = now.plusSeconds(30);
            if (!mapper.claimRecovery(operationId, now, leaseUntil)) continue;
            try {
                executor.execute(() -> recoverClaimed(operationId, leaseUntil));
            } catch (RuntimeException rejected) {
                mapper.completeRecovery(operationId, leaseUntil, now.plusSeconds(5));
                throw rejected;
            }
        }
    }

    private void recoverClaimed(String operationId, java.time.Instant leaseUntil) {
        try {
            creditService.advance(operationId);
        } finally {
            mapper.completeRecovery(operationId, leaseUntil,
                    clock.instant().truncatedTo(ChronoUnit.MICROS).plusSeconds(5));
        }
    }
}
