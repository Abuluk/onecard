package com.onecard.account.dto;

import com.onecard.account.api.dto.AccountStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ChangeAdminAccountStatusDTO(
        @NotBlank @Size(max = 128) String operationId,
        @NotNull AccountStatus targetStatus,
        @NotBlank @Size(max = 256) String reason) {
}
