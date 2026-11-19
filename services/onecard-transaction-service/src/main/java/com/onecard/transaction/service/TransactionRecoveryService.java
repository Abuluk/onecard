package com.onecard.transaction.service;

import com.onecard.transaction.mapper.TransactionDebitMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.scheduling.annotation.Scheduled;

public class TransactionRecoveryService {
    private final TransactionDebitMapper mapper;
    private final TransactionDebitService debitService;
    private final Clock clock;

    public TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService) {
        this(mapper, debitService, Clock.systemUTC());
    }

    TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService, Clock clock) {
        this.mapper = mapper;
        this.debitService = debitService;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${onecard.transaction.recovery.poll-delay-ms:100}")
    public void recoverNext() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String operationId = mapper.nextRecovery(now);
        if (operationId == null) return;
        Instant leaseUntil = now.plusSeconds(30);
        if (!mapper.claimRecovery(operationId, now, leaseUntil)) return;
        try {
            debitService.advance(operationId);
        } finally {
            mapper.completeRecovery(operationId, leaseUntil, clock.instant().truncatedTo(ChronoUnit.MICROS).plusSeconds(5));
        }
    }
}
