package com.onecard.device.api.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public record AccessSigningKeyRotationCommandDTO(
        @NotNull UUID rotationId,
        @NotNull AccessSigningKeyRotationAction action,
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]*$") String previousKeyId,
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]*$") String replacementKeyId,
        @NotBlank @Pattern(regexp = "^Ed25519$") String signatureAlgorithm,
        @NotBlank @Size(max = 256) @Pattern(regexp = "^[A-Za-z0-9+/]+={0,2}$") String replacementPublicKeyX509Base64,
        @NotNull @Future Instant expiresAt,
        @NotNull Instant previousKeyAcceptUntil) {
}
