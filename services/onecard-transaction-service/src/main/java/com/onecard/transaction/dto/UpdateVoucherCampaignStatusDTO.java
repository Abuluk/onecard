package com.onecard.transaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateVoucherCampaignStatusDTO(@NotBlank @Pattern(regexp = "ACTIVE|PAUSED") String status) {
}
