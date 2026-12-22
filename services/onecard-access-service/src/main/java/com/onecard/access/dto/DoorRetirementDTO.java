package com.onecard.access.dto;

import jakarta.validation.constraints.Size;

public record DoorRetirementDTO(@Size(max = 256) String reason) {
}
