package com.onecard.clearing.service;

import com.onecard.clearing.mapper.ReconciliationSourceDifferenceMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionAccountReconciliationService {
    private final ReconciliationSourceSnapshotReader reader;
    private final TransactionAccountReconciliationMatcher matcher;
    private final ReconciliationSourceDifferenceMapper differences;
    private final Clock clock;

    @Autowired
    public TransactionAccountReconciliationService(ReconciliationSourceSnapshotReader reader,
            TransactionAccountReconciliationMatcher matcher, ReconciliationSourceDifferenceMapper differences) {
        this(reader, matcher, differences, Clock.systemUTC());
    }

    TransactionAccountReconciliationService(ReconciliationSourceSnapshotReader reader,
            TransactionAccountReconciliationMatcher matcher, ReconciliationSourceDifferenceMapper differences,
            Clock clock) {
        this.reader = reader;
        this.matcher = matcher;
        this.differences = differences;
        this.clock = clock;
    }

    @Transactional
    public List<TransactionAccountReconciliationMatcher.Difference> reconcile(UUID importId,
            Instant from, Instant to) {
        if (differences.countByImport(importId) > 0) return List.of();
        var transactions = reader.transactions(from, to);
        var journals = reader.accountJournals(from, to);
        List<TransactionAccountReconciliationMatcher.Difference> result = matcher.reconcile(
                transactions.items(), journals.items()).differences();
        if (!result.isEmpty()) {
            differences.insertAll(importId, result, clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
        return result;
    }
}
