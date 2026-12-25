package com.onecard.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

public record CreateSelfServiceRequestDTO(
        @NotNull UUID operationId,
        @NotNull SelfServiceRequestType requestType,
        @NotBlank @Size(max = 256) String detail,
        @Size(max = 128) String pickupLocation,
        LocalDate pickupDate) {
}
