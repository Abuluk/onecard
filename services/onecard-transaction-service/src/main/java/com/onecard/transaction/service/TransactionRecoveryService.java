package com.onecard.transaction.service;

import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.entity.TransactionDebit.State;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Executor;
import org.springframework.scheduling.annotation.Scheduled;

public class TransactionRecoveryService {
    private static final int RECOVERY_SUBMISSION_BATCH = 128;
    private final TransactionDebitMapper mapper;
    private final TransactionDebitService debitService;
    private final Clock clock;
    private final Executor executor;

    public TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService) {
        this(mapper, debitService, Clock.systemUTC(), Runnable::run);
    }

    TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService, Clock clock) {
        this(mapper, debitService, clock, Runnable::run);
    }

    public TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService,
            Clock clock, Executor executor) {
        this.mapper = mapper;
        this.debitService = debitService;
        this.clock = clock;
        this.executor = executor;
    }

    @Scheduled(fixedDelayString = "${onecard.transaction.recovery.poll-delay-ms:100}")
    public void recoverNext() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        for (int submitted = 0; submitted < RECOVERY_SUBMISSION_BATCH; submitted++) {
            String operationId = mapper.nextRecovery(now);
            if (operationId == null) return;
            Instant leaseUntil = now.plusSeconds(30);
            if (!mapper.claimRecovery(operationId, now, leaseUntil)) continue;
            try {
                executor.execute(() -> recoverClaimed(operationId, leaseUntil));
            } catch (RuntimeException rejected) {
                mapper.completeRecovery(operationId, leaseUntil, now.plusSeconds(5));
                throw rejected;
            }
        }
    }

    private void recoverClaimed(String operationId, Instant leaseUntil) {
        try {
            TransactionDebit current = debitService.get(operationId);
            for (int step = 0; step < 4 && !isTerminal(current.state()); step++) {
                TransactionDebit advanced = debitService.advance(operationId);
                if (advanced == null || advanced.state() == current.state()) break;
                current = advanced;
            }
        } finally {
            mapper.completeRecovery(operationId, leaseUntil, clock.instant().truncatedTo(ChronoUnit.MICROS).plusSeconds(5));
        }
    }

    private static boolean isTerminal(State state) {
        return state == State.COMPLETED || state == State.REJECTED || state == State.NEED_REVIEW;
    }
}
