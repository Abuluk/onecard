package com.onecard.device.dto;

import com.onecard.device.api.dto.ControllerFireInterface;
import com.onecard.device.api.dto.ControllerPowerLossMode;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Assessor-submitted hardware declaration for one registered access controller. */
public record ControllerAccessCapabilityDTO(
        @Size(max = 128) String controllerModel,
        @Size(max = 128) String firmwareVersion,
        @Size(max = 64) String protocol,
        @Size(max = 64) String commMethod,
        @Size(max = 64) String readerProtocol,
        @Min(0) Integer localCapacity,
        @Min(0) Integer offlineEventCapacity,
        @Min(0) Long maxOfflineCacheTtlSeconds,
        @NotNull Set<ControllerPowerLossMode> supportedPowerLossModes,
        @NotNull Set<ControllerFireInterface> supportedFireInterfaces,
        @Size(max = 128) String masterSlaveGroupId,
        @Size(max = 128) String controllerLinkProtection,
        @Size(max = 32) String osdpSecureChannelCipher,
        @Size(max = 256) String capabilityEvidenceReference,
        @Size(max = 128) String verificationProfileReference,
        @NotNull Boolean osdpSecureChannelSupported,
        @NotNull Boolean osdpSecureChannelEnforced,
        @NotNull Boolean controllerLinkProtectionVerified,
        @NotNull Boolean firmwareAttested,
        @NotNull Boolean firmwareConsistentAcrossMasterSlave,
        @NotNull Boolean deviceWhiteListed,
        @NotNull Boolean nationalCryptoCredentialChainVerified,
        @NotNull Boolean verified) {

    public ControllerAccessCapabilityDTO {
        if (supportedPowerLossModes != null) supportedPowerLossModes = Set.copyOf(supportedPowerLossModes);
        if (supportedFireInterfaces != null) supportedFireInterfaces = Set.copyOf(supportedFireInterfaces);
    }
}
