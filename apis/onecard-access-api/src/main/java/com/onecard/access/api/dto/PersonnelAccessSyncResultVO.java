package com.onecard.access.api.dto;

import java.util.UUID;

public record PersonnelAccessSyncResultVO(UUID eventId, String personId, long sourceRevision,
        PersonnelAccessSyncStatus status, int permissionChanges) {
}
