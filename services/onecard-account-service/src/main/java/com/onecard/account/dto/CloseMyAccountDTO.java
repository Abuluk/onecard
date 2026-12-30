package com.onecard.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CloseMyAccountDTO(@NotNull UUID operationId, @NotBlank @Size(max = 256) String reason) { }
