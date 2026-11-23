package com.onecard.transaction.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record TransactionCreditOutcomeDTO(
        @NotNull UUID accountId,
        @NotNull TransactionCurrencyCode currency,
        @NotNull TransactionCreditOutcome outcome,
        UUID journalId,
        @Size(max = 128) String reason) {
}
