package com.onecard.access.service;

import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.api.dto.PersonnelAccessAssignmentDTO;
import com.onecard.access.api.dto.PersonnelEmploymentStatus;
import com.onecard.access.api.dto.PersonnelMasterEventDTO;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class PersonnelAccessMappingService {

    private static final String PERSONNEL_SOURCE_SYSTEM = "hr-master";

    public AccessPermissionDTO map(PersonnelMasterEventDTO event, PersonnelAccessAssignmentDTO assignment,
            String tenantId) {
        Objects.requireNonNull(event);
        Objects.requireNonNull(assignment);
        if (tenantId == null || tenantId.isBlank() || event.sourceRevision() < 1
                || !assignment.validUntil().isAfter(assignment.validFrom())) {
            throw new IllegalArgumentException("Tenant, source revision, and a valid assignment window are required");
        }
        AccessPermissionStatus status = event.employmentStatus() == PersonnelEmploymentStatus.ACTIVE
                ? AccessPermissionStatus.ACTIVE : AccessPermissionStatus.REVOKED;
        return new AccessPermissionDTO(tenantId, PERSONNEL_SOURCE_SYSTEM, event.personId(),
                assignment.permissionRef(), assignment.scopeRef(), event.sourceRevision(), assignment.validFrom(),
                assignment.validUntil(), status);
    }
}
