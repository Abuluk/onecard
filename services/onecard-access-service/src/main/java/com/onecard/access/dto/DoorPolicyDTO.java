package com.onecard.access.dto;

import com.onecard.access.entity.DoorType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record DoorPolicyDTO(
        @NotNull DoorType doorType,
        @NotBlank @Size(max = 128) String securityZone,
        DoorPolicyFireAction fireAction,
        DoorPolicyPowerLossBehavior powerLossBehavior,
        Boolean fireReviewApproved,
        @Size(max = 256) String fireEvidenceReference,
        DoorPolicyNetworkMode networkMode,
        @PositiveOrZero Integer cacheCapacity,
        @PositiveOrZero Long cacheTtlSeconds,
        @Positive Long revocationSlaSeconds,
        @Positive Long maximumOfflineWindowSeconds,
        @PositiveOrZero Integer expectedOfflineEvents,
        @Digits(integer = 17, fraction = 2) BigDecimal offlineConsumptionCap,
        @Digits(integer = 17, fraction = 2) BigDecimal approvedOfflineConsumptionCeiling,
        @Size(max = 256) String consumptionCapEvidenceReference,
        @Size(max = 5) List<@NotNull DoorPolicyRecoveryStep> recoveryOrder,
        Boolean recoveryOrderApproved,
        Long permissionSnapshotTtlSeconds,
        Long credentialSnapshotTtlSeconds,
        Long consumptionSnapshotTtlSeconds,
        @Positive Integer peakPeople,
        @DecimalMin("1.20") @DecimalMax("1.50") @Digits(integer = 1, fraction = 2) BigDecimal capacityFactor) {

    public DoorPolicyDTO {
        if (recoveryOrder != null) recoveryOrder = Collections.unmodifiableList(new ArrayList<>(recoveryOrder));
    }
}
