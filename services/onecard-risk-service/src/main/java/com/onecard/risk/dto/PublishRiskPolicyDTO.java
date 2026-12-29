package com.onecard.risk.dto;

import com.onecard.risk.api.dto.PublishRiskRulesDTO;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record PublishRiskPolicyDTO(
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal accountSingle,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal accountDaily,
        @NotNull @Min(0) Long accountCount,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal cardSingle,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal cardDaily,
        @NotNull @Min(0) Long cardCount,
        @NotBlank @Size(max = 256) String reason) {
    public PublishRiskRulesDTO toCommand() {
        return new PublishRiskRulesDTO(accountSingle, accountDaily, accountCount, cardSingle, cardDaily, cardCount, reason);
    }
}
