package com.onecard.access.service;

import com.onecard.access.api.dto.AccessPermissionStatus;
import com.onecard.access.api.dto.PersonnelAccessAssignmentDTO;
import com.onecard.access.api.dto.PersonnelEmploymentStatus;
import com.onecard.access.api.dto.PersonnelMasterEventDTO;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PersonnelAccessMappingServiceTest {

    private final PersonnelAccessMappingService service = new PersonnelAccessMappingService();

    @Test
    void mapsOnlyStablePersonReferenceAndAccessAssignmentIntoThePermissionContract() throws Exception {
        PersonnelMasterEventDTO event = event(PersonnelEmploymentStatus.ACTIVE, 12);
        PersonnelAccessAssignmentDTO assignment = new PersonnelAccessAssignmentDTO("north-egress",
                "north-zone", Instant.parse("2026-12-10T00:00:00Z"), Instant.parse("2026-12-11T00:00:00Z"));

        var permission = service.map(event, assignment, "school-a");
        String serializedPermission = JsonMapper.builder().build().writeValueAsString(permission);

        assertThat(permission.tenantId()).isEqualTo("school-a");
        assertThat(permission.sourceSystem()).isEqualTo("hr-master");
        assertThat(permission.sourceSubjectRef()).isEqualTo("person-00017");
        assertThat(permission.sourceRevision()).isEqualTo(12);
        assertThat(permission.status()).isEqualTo(AccessPermissionStatus.ACTIVE);
        assertThat(serializedPermission).doesNotContain("Synthetic Person", "departmentCode", "document-ref",
                "card-ref");
    }

    @Test
    void mapsLeaveTerminationAndFreezeToRevocationWhileKeepingPersonIdStable() {
        PersonnelAccessAssignmentDTO assignment = new PersonnelAccessAssignmentDTO("north-egress", "north-zone",
                Instant.parse("2026-12-10T00:00:00Z"), Instant.parse("2026-12-11T00:00:00Z"));

        for (PersonnelEmploymentStatus status : new PersonnelEmploymentStatus[]{PersonnelEmploymentStatus.ON_LEAVE,
                PersonnelEmploymentStatus.TERMINATED, PersonnelEmploymentStatus.FROZEN}) {
            var permission = service.map(event(status, 13), assignment, "school-a");
            assertThat(permission.sourceSubjectRef()).isEqualTo("person-00017");
            assertThat(permission.status()).isEqualTo(AccessPermissionStatus.REVOKED);
        }
    }

    @Test
    void rejectsInvalidAssignmentTimeWindow() {
        PersonnelAccessAssignmentDTO assignment = new PersonnelAccessAssignmentDTO("north-egress", "north-zone",
                Instant.parse("2026-12-11T00:00:00Z"), Instant.parse("2026-12-10T00:00:00Z"));

        assertThatThrownBy(() -> service.map(event(PersonnelEmploymentStatus.ACTIVE, 1), assignment, "school-a"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static PersonnelMasterEventDTO event(PersonnelEmploymentStatus status, long revision) {
        return new PersonnelMasterEventDTO(UUID.randomUUID(), revision, "person-00017", "Synthetic Person",
                "DEPT-02", "FORMAL", status, "document-ref-ignored", LocalDate.parse("2021-03-01"), null,
                "card-ref-ignored");
    }
}
