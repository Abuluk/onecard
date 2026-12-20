package com.onecard.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record IssueAdminCardDTO(
        @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]*$") String operationId,
        @NotBlank @Size(max = 64) String issuer,
        @NotBlank @Size(min = 16, max = 255) String opaqueToken) {
}
