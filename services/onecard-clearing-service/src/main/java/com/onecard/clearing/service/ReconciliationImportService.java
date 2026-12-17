package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
        if (request.businessDay() == null) {
            throw new BizException("RECONCILIATION_BUSINESS_DAY_REQUIRED", "Reconciliation business day is required");
        }
        String reason = request.recheckReason() == null ? null : request.recheckReason().trim();
        if ((request.recheckOfImportId() == null) != (reason == null || reason.isBlank())) {
            throw new BizException("RECONCILIATION_RECHECK_INVALID",
                    "A source recheck must include both its prior import and an explanation");
        }
        LocalDate businessDay = request.businessDay();
        Instant from = ClearingBusinessDay.from(businessDay).truncatedTo(ChronoUnit.MICROS);
        Instant to = ClearingBusinessDay.to(businessDay).truncatedTo(ChronoUnit.MICROS);
        Instant registeredAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        ReconciliationImportDTO normalized = new ReconciliationImportDTO(request.channelId(), request.batchId(),
                request.objectRef(), request.objectSha256(), request.rowCount(), businessDay,
                request.recheckOfImportId(), reason);
        int importRevision = expectedRevision(normalized);
        ReconciliationImport existing = mapper.findByBatch(normalized.channelId(), normalized.batchId());
        if (existing != null) {
            if (!sameRegistration(existing, normalized, from, to, importRevision)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Reconciliation import identity conflicts with existing content");
            }
            return existing;
        }
        if (request.recheckOfImportId() != null) validateRecheck(request, businessDay, from, to, registeredAt);
        else if (mapper.countByDigestAndBusinessDay(request.channelId(), request.objectSha256(), businessDay) > 0) {
            throw new BizException("RECONCILIATION_RECHECK_REQUIRED",
                    "An existing business-day import must be rechecked through its prior import");
        }
        UUID importId = UUID.randomUUID();
        try {
            mapper.insert(importId, normalized, ALIPAY_RECONCILIATION_RULE_VERSION, importRevision, registeredAt);
        } catch (DuplicateKeyException conflict) {
            ReconciliationImport concurrent = mapper.findByBatch(normalized.channelId(), normalized.batchId());
            if (concurrent == null || !sameRegistration(concurrent, normalized, from, to, importRevision)) {
                throw new BizException("IDEMPOTENCY_CONFLICT", "Reconciliation import identity conflicts with existing content");
            }
            return concurrent;
        }
        return mapper.findByBatch(normalized.channelId(), normalized.batchId());
    }

    private int expectedRevision(ReconciliationImportDTO request) {
        if (request.recheckOfImportId() == null) return 0;
        ReconciliationImport previous = mapper.findById(request.recheckOfImportId());
        return previous == null ? -1 : previous.importRevision() + 1;
    }

    private void validateRecheck(ReconciliationImportDTO request, LocalDate businessDay,
            Instant from, Instant to, Instant registeredAt) {
        ReconciliationImport previous = mapper.findByIdForUpdate(request.recheckOfImportId());
        if (previous == null || !previous.channelId().equals(request.channelId())
                || !previous.objectSha256().equalsIgnoreCase(request.objectSha256())
                || !previous.objectRef().equals(request.objectRef())
                || !previous.rowCount().equals(request.rowCount())
                || !businessDay.equals(previous.businessDay())
                || !from.equals(previous.from()) || !to.equals(previous.to())
                || !Set.of("MATCHED", "MANUAL_REVIEW").contains(previous.status())
                || mapper.countByBatch(request.channelId(), request.batchId()) > 0
                || mapper.countRechecks(previous.importId()) != 0) {
            throw new BizException("RECONCILIATION_RECHECK_CONFLICT",
                    "Source recheck must reference the unchanged terminal business-day import");
        }
        if (registeredAt.isAfter(ClearingBusinessDay.recheckDeadline(businessDay))) {
            throw new BizException("RECONCILIATION_RECHECK_EXPIRED",
                    "The 72-hour source recheck window has expired");
        }
    }

    private static boolean sameRegistration(ReconciliationImport existing, ReconciliationImportDTO request,
            Instant from, Instant to, int importRevision) {
        return importRevision >= 0 && existing.importRevision() == importRevision
                && existing.objectSha256().equalsIgnoreCase(request.objectSha256())
                && existing.objectRef().equals(request.objectRef())
                && existing.rowCount().equals(request.rowCount())
                && request.businessDay().equals(existing.businessDay())
                && from.equals(existing.from()) && to.equals(existing.to())
                && java.util.Objects.equals(request.recheckOfImportId(), existing.recheckOfImportId())
                && java.util.Objects.equals(request.recheckReason(), existing.recheckReason());
    }
}
