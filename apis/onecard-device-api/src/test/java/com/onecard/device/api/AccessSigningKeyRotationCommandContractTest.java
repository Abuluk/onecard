package com.onecard.device.api;

import com.onecard.device.api.dto.AccessSigningKeyRotationAction;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandDTO;
import com.onecard.common.result.Result;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccessSigningKeyRotationCommandContractTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsAWellFormedSigningKeyRotationCommand() {
        AccessSigningKeyRotationCommandDTO request = new AccessSigningKeyRotationCommandDTO(UUID.randomUUID(),
                AccessSigningKeyRotationAction.PREPARE, "access-key-v1", "access-key-v2", "Ed25519",
                "MCowBQYDK2VwAyEA", Instant.parse("2030-01-01T00:00:00Z"),
                Instant.parse("9999-12-31T23:59:59Z"));

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void rejectsInvalidKeyMetadataAndExpiredCommand() {
        AccessSigningKeyRotationCommandDTO request = new AccessSigningKeyRotationCommandDTO(null, null,
                "invalid key", "", "RSA", "not-base64", Instant.parse("2020-01-01T00:00:00Z"), null);

        assertThat(validator.validate(request)).isNotEmpty();
    }

    @Test
    void deviceCommandFallbackReturnsAFailureResultWithoutThrowing() {
        DeviceSigningKeyRotationApi api = new DeviceSigningKeyRotationClientFallbackFactory()
                .create(new IllegalStateException("temporary device service failure"));
        AccessSigningKeyRotationCommandDTO request = new AccessSigningKeyRotationCommandDTO(UUID.randomUUID(),
                AccessSigningKeyRotationAction.PREPARE, "access-key-v1", "access-key-v2", "Ed25519",
                "MCowBQYDK2VwAyEA", Instant.parse("2030-01-01T00:00:00Z"),
                Instant.parse("9999-12-31T23:59:59Z"));

        Result<?> result = api.createSigningKeyRotationCommand("school-a", "controller-1", "rotation-prepare-1",
                request);

        assertThat(result.code()).isEqualTo("DEVICE_UNAVAILABLE");
    }
}
