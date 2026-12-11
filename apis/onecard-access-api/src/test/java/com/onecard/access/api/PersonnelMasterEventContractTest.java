package com.onecard.access.api;

import com.onecard.access.api.dto.PersonnelAccessAssignmentDTO;
import com.onecard.access.api.dto.PersonnelEmploymentStatus;
import com.onecard.access.api.dto.PersonnelMasterEventDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PersonnelMasterEventContractTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void validatesTheRequiredMinimizedHrMasterEventFields() {
        PersonnelMasterEventDTO event = new PersonnelMasterEventDTO(UUID.randomUUID(), 3, "person-00017",
                "Synthetic Person", "DEPT-02", "FORMAL", PersonnelEmploymentStatus.ACTIVE, "doc-ref",
                LocalDate.parse("2021-03-01"), null, "card-ref");

        assertThat(validator.validate(event)).isEmpty();
    }

    @Test
    void rejectsMissingStablePersonIdAndZeroSourceRevision() {
        PersonnelMasterEventDTO event = new PersonnelMasterEventDTO(UUID.randomUUID(), 0, " ",
                "Synthetic Person", "DEPT-02", "FORMAL", PersonnelEmploymentStatus.ACTIVE, "doc-ref",
                LocalDate.parse("2021-03-01"), null, "card-ref");

        assertThat(validator.validate(event)).isNotEmpty();
    }

    @Test
    void rejectsTerminationOnOrBeforeTheHireDate() {
        PersonnelMasterEventDTO event = new PersonnelMasterEventDTO(UUID.randomUUID(), 1, "person-00017",
                "Synthetic Person", "DEPT-02", "FORMAL", PersonnelEmploymentStatus.TERMINATED, "doc-ref",
                LocalDate.parse("2021-03-01"), LocalDate.parse("2021-03-01"), "card-ref");

        assertThat(validator.validate(event)).isNotEmpty();
    }

    @Test
    void requiresAnExplicitBoundedAccessAssignment() {
        PersonnelAccessAssignmentDTO assignment = new PersonnelAccessAssignmentDTO("north-egress", "north-zone",
                Instant.parse("2026-12-10T00:00:00Z"), Instant.parse("2026-12-11T00:00:00Z"));

        assertThat(validator.validate(assignment)).isEmpty();
        assertThat(validator.validate(new PersonnelAccessAssignmentDTO("", "", null, null))).isNotEmpty();
    }
}
