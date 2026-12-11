package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationImportService {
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
        UUID importId = UUID.randomUUID();
        try {
            mapper.insert(importId, request, clock.instant().truncatedTo(ChronoUnit.MICROS));
        } catch (DuplicateKeyException conflict) {
            ReconciliationImport existing = mapper.findByBatch(request.channelId(), request.batchId());
            if (existing == null) existing = mapper.findByDigest(request.channelId(), request.objectSha256());
            if (existing == null || !existing.objectSha256().equalsIgnoreCase(request.objectSha256())
                    || !existing.objectRef().equals(request.objectRef())
                    || !existing.rowCount().equals(request.rowCount())) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Reconciliation import identity conflicts with existing content");
            }
            return existing;
        }
        return mapper.findByBatch(request.channelId(), request.batchId());
    }
}
