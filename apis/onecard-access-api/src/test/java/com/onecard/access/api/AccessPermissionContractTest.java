package com.onecard.access.api;

import com.onecard.access.api.dto.AccessPermissionDTO;
import com.onecard.access.api.dto.AccessPermissionStatus;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AccessPermissionContractTest {

    private static final jakarta.validation.ValidatorFactory VALIDATOR_FACTORY =
            Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = VALIDATOR_FACTORY.getValidator();

    @AfterAll
    static void closeValidatorFactory() {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void acceptsOpaqueSourceReferencesAndAValidTimeWindow() {
        var permission = new AccessPermissionDTO(
                "school-a",
                "school-personnel-master",
                "subject-314",
                "grant-27",
                "scope-north",
                1,
                Instant.parse("2026-12-08T00:00:00Z"),
                Instant.parse("2026-12-09T00:00:00Z"),
                AccessPermissionStatus.ACTIVE);

        assertThat(VALIDATOR.validate(permission)).isEmpty();
    }

    @Test
    void rejectsAnInvalidPermissionTimeWindow() {
        var permission = new AccessPermissionDTO(
                "school-a",
                "school-personnel-master",
                "subject-314",
                "grant-27",
                "scope-north",
                1,
                Instant.parse("2026-12-09T00:00:00Z"),
                Instant.parse("2026-12-08T00:00:00Z"),
                AccessPermissionStatus.ACTIVE);

        assertThat(VALIDATOR.validate(permission))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("validTimeWindow");
    }

    @Test
    void rejectsBlankSubjectReferences() {
        var permission = new AccessPermissionDTO(
                "school-a",
                "school-personnel-master",
                " ",
                "grant-27",
                "scope-north",
                1,
                Instant.parse("2026-12-08T00:00:00Z"),
                Instant.parse("2026-12-09T00:00:00Z"),
                AccessPermissionStatus.ACTIVE);

        assertThat(VALIDATOR.validate(permission))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("sourceSubjectRef");
    }
}
