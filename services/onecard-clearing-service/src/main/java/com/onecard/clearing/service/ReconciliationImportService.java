package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationImportService {
    public static final String ALIPAY_RECONCILIATION_RULE_VERSION = "alipay-reconciliation-v1";
    public static final Set<String> ALIPAY_CHANNELS = Set.of("ALIPAY_DEV", "ALIPAY_PRECREATE_DEV");
    private final ReconciliationImportMapper mapper;
    private final Clock clock;

    @Autowired
    public ReconciliationImportService(ReconciliationImportMapper mapper) {
        this(mapper, Clock.systemUTC());
    }

    ReconciliationImportService(ReconciliationImportMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public ReconciliationImport register(ReconciliationImportDTO request) {
        if (!ALIPAY_CHANNELS.contains(request.channelId())) {
            throw new BizException("RECONCILIATION_CHANNEL_UNSUPPORTED", "Only Alipay reconciliation files are enabled");
        }
        if (request.from() == null || request.to() == null) {
            throw new BizException("RECONCILIATION_RANGE_INVALID", "Reconciliation range is required");
        }
        Instant from = request.from().truncatedTo(ChronoUnit.MICROS);
        Instant to = request.to().truncatedTo(ChronoUnit.MICROS);
        if (!from.isBefore(to) || Duration.between(from, to).compareTo(Duration.ofDays(2)) > 0) {
            throw new BizException("RECONCILIATION_RANGE_INVALID",
                    "Reconciliation range must be positive and at most two days");
        }
        ReconciliationImportDTO normalized = new ReconciliationImportDTO(request.channelId(), request.batchId(),
                request.objectRef(), request.objectSha256(), request.rowCount(), from, to);
        UUID importId = UUID.randomUUID();
        try {
            mapper.insert(importId, normalized, ALIPAY_RECONCILIATION_RULE_VERSION,
                    clock.instant().truncatedTo(ChronoUnit.MICROS));
        } catch (DuplicateKeyException conflict) {
            ReconciliationImport existing = mapper.findByBatch(normalized.channelId(), normalized.batchId());
            if (existing == null) existing = mapper.findByDigest(normalized.channelId(), normalized.objectSha256());
            if (existing == null || !existing.objectSha256().equalsIgnoreCase(request.objectSha256())
                    || !existing.objectRef().equals(request.objectRef())
                    || !existing.rowCount().equals(request.rowCount())
                    || !from.equals(existing.from()) || !to.equals(existing.to())) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Reconciliation import identity conflicts with existing content");
            }
            return existing;
        }
        return mapper.findByBatch(normalized.channelId(), normalized.batchId());
    }
}
