package com.onecard.clearing.service;

import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.mapper.ReconciliationDifferenceQueryMapper;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationDifferenceQueryService {
    private final ReconciliationImportMapper imports;
    private final ReconciliationDifferenceQueryMapper differences;

    public ReconciliationDifferenceQueryService(ReconciliationImportMapper imports,
            ReconciliationDifferenceQueryMapper differences) {
        this.imports = imports;
        this.differences = differences;
    }

    @Transactional(readOnly = true)
    public DifferencePage page(UUID importId, UUID afterDifferenceId, String afterRecordType, int limit) {
        if ((afterDifferenceId == null) != (afterRecordType == null)) {
            throw new BizException("VALIDATION_ERROR", "Difference cursor id and type must be provided together");
        }
        ReconciliationImport registration = imports.findById(importId);
        if (registration == null) throw new BizException("NOT_FOUND", "Reconciliation import was not found");
        var page = differences.findPage(importId, afterDifferenceId, afterRecordType, limit);
        return new DifferencePage(page.items(), page.nextDifferenceId(), page.nextRecordType(), page.hasMore());
    }

    public record DifferencePage(java.util.List<ReconciliationDifferenceQueryMapper.DifferenceRow> items,
            UUID nextDifferenceId, String nextRecordType, boolean hasMore) {
        public DifferencePage {
            items = java.util.List.copyOf(items);
        }
    }
}
