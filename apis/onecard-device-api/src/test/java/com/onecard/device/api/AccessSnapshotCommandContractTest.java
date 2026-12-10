package com.onecard.device.api;

import com.onecard.device.api.dto.AccessSnapshotCommandCreateDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AccessSnapshotCommandContractTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void acceptsAWellFormedSignedSnapshotCommand() throws Exception {
        AccessSnapshotCommandCreateDTO request = new AccessSnapshotCommandCreateDTO(
                UUID.randomUUID(), "north-zone", 1, "a".repeat(64), Instant.parse("2030-01-01T00:00:00Z"),
                jsonMapper.readTree("{\"keyId\":\"dev-key-1\"}"));

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void rejectsAnInvalidDigestAndNonObjectPayload() throws Exception {
        AccessSnapshotCommandCreateDTO request = new AccessSnapshotCommandCreateDTO(
                UUID.randomUUID(), "north-zone", 1, "invalid", Instant.parse("2030-01-01T00:00:00Z"),
                jsonMapper.readTree("[]"));

        assertThat(validator.validate(request)).hasSize(2);
    }

    @Test
    void acceptsAnOptionalSignedCredentialSnapshotEnvelope() throws Exception {
        AccessSnapshotCommandCreateDTO request = new AccessSnapshotCommandCreateDTO(
                UUID.randomUUID(), "north-zone", 1, "a".repeat(64), Instant.parse("2030-01-01T00:00:00Z"),
                jsonMapper.readTree("{\"keyId\":\"dev-key-1\"}"),
                jsonMapper.readTree("{\"keyId\":\"dev-key-1\"}"),
                jsonMapper.readTree("{\"keyId\":\"dev-key-1\"}"));

        assertThat(validator.validate(request)).isEmpty();
    }
}
