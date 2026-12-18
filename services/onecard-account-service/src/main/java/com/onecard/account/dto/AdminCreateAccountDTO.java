package com.onecard.account.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminCreateAccountDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9._@-]{3,128}$") String username,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 64) String subjectSource,
        @NotBlank @Size(max = 128) String subjectRef,
        @NotBlank @Size(min = 12, max = 128) String temporaryPassword) {
}
