package com.onecard.device.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Read-only, evidence-backed controller capability contract owned by the device service. */
public record ControllerAccessCapabilityVO(
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String deviceId,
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
        boolean osdpSecureChannelSupported,
        boolean osdpSecureChannelEnforced,
        boolean controllerLinkProtectionVerified,
        boolean firmwareAttested,
        boolean firmwareConsistentAcrossMasterSlave,
        boolean deviceWhiteListed,
        boolean nationalCryptoCredentialChainVerified,
        boolean verified) {

    public ControllerAccessCapabilityVO {
        if (supportedPowerLossModes != null) {
            supportedPowerLossModes = Set.copyOf(supportedPowerLossModes);
        }
        if (supportedFireInterfaces != null) {
            supportedFireInterfaces = Set.copyOf(supportedFireInterfaces);
        }
    }

    @AssertTrue(message = "Verified controller capabilities require complete evidence and security checks")
    @JsonIgnore
    public boolean isVerifiedCapabilityComplete() {
        return !verified
                || (hasText(controllerModel)
                        && hasText(firmwareVersion)
                        && hasText(protocol)
                        && hasText(commMethod)
                        && hasText(readerProtocol)
                        && localCapacity != null
                        && localCapacity > 0
                        && offlineEventCapacity != null
                        && offlineEventCapacity >= 0
                        && maxOfflineCacheTtlSeconds != null
                        && supportedPowerLossModes != null
                        && !supportedPowerLossModes.isEmpty()
                        && supportedFireInterfaces != null
                        && !supportedFireInterfaces.isEmpty()
                        && hasText(capabilityEvidenceReference)
                        && hasText(verificationProfileReference)
                        && hasText(controllerLinkProtection)
                        && hasText(osdpSecureChannelCipher)
                        && "OSDP".equalsIgnoreCase(readerProtocol)
                        && "AES-128".equalsIgnoreCase(osdpSecureChannelCipher)
                        && osdpSecureChannelSupported
                        && osdpSecureChannelEnforced
                        && controllerLinkProtectionVerified
                        && firmwareAttested
                        && (!hasText(masterSlaveGroupId) || firmwareConsistentAcrossMasterSlave)
                        && deviceWhiteListed);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
