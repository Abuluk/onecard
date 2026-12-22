package com.onecard.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DoorGroupMemberDTO(@NotBlank @Size(max = 128) String personId) {
}
