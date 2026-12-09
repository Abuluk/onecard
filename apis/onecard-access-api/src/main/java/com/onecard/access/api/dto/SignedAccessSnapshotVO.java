package com.onecard.access.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignedAccessSnapshotVO(
        @NotNull @Valid AccessSnapshotPayloadDTO payload,
        @NotBlank @Pattern(regexp = "^SHA-256$") String digestAlgorithm,
        @NotBlank @Pattern(regexp = "^[a-f0-9]{64}$") String contentDigest,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$") String keyId,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$") String signatureAlgorithm,
        @NotBlank @Size(max = 4096) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String signature) {
}
