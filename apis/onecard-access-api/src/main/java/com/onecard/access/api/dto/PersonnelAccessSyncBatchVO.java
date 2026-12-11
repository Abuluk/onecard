package com.onecard.access.api.dto;

import java.util.List;

public record PersonnelAccessSyncBatchVO(List<PersonnelAccessSyncResultVO> results) {
    public PersonnelAccessSyncBatchVO {
        results = List.copyOf(results);
    }
}
