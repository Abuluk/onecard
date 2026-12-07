package com.onecard.transaction.service;

import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.entity.TransactionDebit.State;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;

public class TransactionRecoveryService {
    private static final int RECOVERY_SUBMISSION_BATCH = 128;
    private final TransactionDebitMapper mapper;
    private final TransactionDebitService debitService;
    private final Clock clock;
    private final Executor executor;
    private final Semaphore workerPermits;

    public TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService) {
        this(mapper, debitService, Clock.systemUTC(), Runnable::run, RECOVERY_SUBMISSION_BATCH);
    }

    TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService, Clock clock) {
        this(mapper, debitService, clock, Runnable::run, RECOVERY_SUBMISSION_BATCH);
    }

    public TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService,
            Clock clock, Executor executor) {
        this(mapper, debitService, clock, executor, RECOVERY_SUBMISSION_BATCH);
    }

    public TransactionRecoveryService(TransactionDebitMapper mapper, TransactionDebitService debitService,
            Clock clock, Executor executor, int workerCount) {
        if (workerCount < 1 || workerCount > RECOVERY_SUBMISSION_BATCH) {
            throw new IllegalArgumentException("Recovery worker count must be 1..128");
        }
        this.mapper = mapper;
        this.debitService = debitService;
        this.clock = clock;
        this.executor = executor;
        this.workerPermits = new Semaphore(workerCount);
    }

    @Scheduled(fixedDelayString = "${onecard.transaction.recovery.poll-delay-ms:100}")
    public synchronized void recoverNext() {
        int availableWorkers = workerPermits.availablePermits();
        if (availableWorkers == 0) return;
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        int batchSize = Math.min(availableWorkers, RECOVERY_SUBMISSION_BATCH);
        for (String operationId : mapper.nextRecoveryBatch(now, batchSize)) {
            if (!workerPermits.tryAcquire()) break;
            Instant leaseUntil = now.plusSeconds(30);
            boolean claimed;
            try {
                claimed = mapper.claimRecovery(operationId, now, leaseUntil);
            } catch (RuntimeException failure) {
                workerPermits.release();
                throw failure;
            }
            if (!claimed) {
                workerPermits.release();
                continue;
            }
            AtomicBoolean taskStarted = new AtomicBoolean();
            try {
                executor.execute(() -> {
                    taskStarted.set(true);
                    try {
                        recoverClaimed(operationId, leaseUntil);
                    } finally {
                        workerPermits.release();
                    }
                });
            } catch (RuntimeException rejected) {
                if (!taskStarted.get()) {
                    try {
                        mapper.completeRecovery(operationId, leaseUntil, now.plusSeconds(5));
                    } finally {
                        workerPermits.release();
                    }
                }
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
