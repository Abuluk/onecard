package com.onecard.clearing.service;

import com.onecard.clearing.mapper.ReconciliationSourceDifferenceMapper;
import com.onecard.clearing.mapper.ReconciliationSourceSnapshotMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.HexFormat;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionAccountReconciliationService {
    private final ReconciliationSourceSnapshotReader reader;
    private final TransactionAccountReconciliationMatcher matcher;
    private final ReconciliationSourceDifferenceMapper differences;
    private final ReconciliationSourceSnapshotMapper sourceSnapshots;
    private final JsonMapper json;
    private final Clock clock;

    @Autowired
    public TransactionAccountReconciliationService(ReconciliationSourceSnapshotReader reader,
            TransactionAccountReconciliationMatcher matcher, ReconciliationSourceDifferenceMapper differences,
            ReconciliationSourceSnapshotMapper sourceSnapshots, JsonMapper json) {
        this(reader, matcher, differences, sourceSnapshots, json, Clock.systemUTC());
    }

    TransactionAccountReconciliationService(ReconciliationSourceSnapshotReader reader,
            TransactionAccountReconciliationMatcher matcher, ReconciliationSourceDifferenceMapper differences,
            ReconciliationSourceSnapshotMapper sourceSnapshots, JsonMapper json, Clock clock) {
        this.reader = reader;
        this.matcher = matcher;
        this.differences = differences;
        this.sourceSnapshots = sourceSnapshots;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public List<TransactionAccountReconciliationMatcher.Difference> reconcile(UUID importId,
            Instant from, Instant to,
            List<TransactionAccountReconciliationMatcher.PaymentAccountOperationEvidence> paymentOperations) {
        if (sourceSnapshots.countByImportAndSource(importId, "TRANSACTION") > 0
                && sourceSnapshots.countByImportAndSource(importId, "ACCOUNT") > 0) {
            return differences.findByImport(importId);
        }
        var transactions = reader.transactions(from, to);
        var journals = reader.accountJournals(from, to);
        List<TransactionAccountReconciliationMatcher.Difference> result = matcher.reconcile(
                transactions.items(), journals.items(), paymentOperations).differences();
        Instant recordedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        sourceSnapshots.insert(importId, "TRANSACTION", transactions.snapshotAt(), transactions.completeThrough(),
                transactions.complete(), transactions.items().size(), digest(transactions.items()), recordedAt);
        sourceSnapshots.insert(importId, "ACCOUNT", journals.snapshotAt(), journals.completeThrough(),
                journals.complete(), journals.items().size(), digest(journals.items()), recordedAt);
        if (!result.isEmpty()) {
            differences.insertAll(importId, result, recordedAt);
            return differences.findByImport(importId);
        }
        return result;
    }

    public List<TransactionAccountReconciliationMatcher.Difference> differences(UUID importId) {
        return differences.findByImport(importId);
    }

    private String digest(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
