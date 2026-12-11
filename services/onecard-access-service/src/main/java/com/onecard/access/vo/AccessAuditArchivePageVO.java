package com.onecard.access.vo;

import com.onecard.access.service.AccessAuditArchiveService;

import java.util.List;

public record AccessAuditArchivePageVO(long total, int page, int size, List<AccessAuditArchiveVO> records) {

    public static AccessAuditArchivePageVO from(AccessAuditArchiveService.ArchivePage page) {
        return new AccessAuditArchivePageVO(page.total(), page.page(), page.size(),
                page.records().stream().map(AccessAuditArchiveVO::from).toList());
    }
}
