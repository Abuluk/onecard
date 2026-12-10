package com.onecard.device.api;

import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.api.dto.ControllerFireInterface;
import com.onecard.device.api.dto.ControllerPowerLossMode;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ControllerAccessCapabilityContractTest {

    private static final ValidatorFactory VALIDATOR_FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = VALIDATOR_FACTORY.getValidator();

    @AfterAll
    static void closeValidatorFactory() {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void permitsPendingHardwareSelectionWithoutClaimingVerifiedCapabilities() {
        var capability = new ControllerAccessCapabilityVO("school-a", "controller-1", null, null, null, null, null,
                null, null, null, Set.of(), Set.of(), null, null, null, null, null, false, false, false, false,
                false, false, false, false);

        assertThat(VALIDATOR.validate(capability)).isEmpty();
    }

    @Test
    void rejectsVerifiedCapabilitiesWithoutTheSecureReaderAndEvidenceProfile() {
        var capability = new ControllerAccessCapabilityVO("school-a", "controller-1", "model-1", "fw-1",
                "HTTPS_JSON", "IP", "WIEGAND", 1000, 1000, 600L,
                Set.of(ControllerPowerLossMode.POWER_FAILS_OPEN),
                Set.of(ControllerFireInterface.DRY_CONTACT), null, "TLS", null, "evidence-1", "profile-1",
                true, true, true, true, false, true, true, true);

        assertThat(VALIDATOR.validate(capability))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("verifiedCapabilityComplete");
    }

    @Test
    void requiresMatchingMasterSlaveFirmwareEvidenceOnlyWhenTheTopologyUsesMasterSlave() {
        var capabilityWithoutMasterSlave = verifiedCapability(null, false);
        var capabilityWithMasterSlave = verifiedCapability("master-slave-group", false);

        assertThat(VALIDATOR.validate(capabilityWithoutMasterSlave)).isEmpty();
        assertThat(VALIDATOR.validate(capabilityWithMasterSlave))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("verifiedCapabilityComplete");
    }

    @Test
    void capabilitySetsAreDefensiveCopies() {
        EnumSet<ControllerPowerLossMode> mutablePowerModes = EnumSet.of(ControllerPowerLossMode.POWER_FAILS_OPEN);
        EnumSet<ControllerFireInterface> mutableFireInterfaces = EnumSet.of(ControllerFireInterface.DRY_CONTACT);
        var capability = verifiedCapability(null, true, mutablePowerModes, mutableFireInterfaces);

        mutablePowerModes.clear();
        mutableFireInterfaces.clear();

        assertThat(capability.supportedPowerLossModes()).containsExactly(ControllerPowerLossMode.POWER_FAILS_OPEN);
        assertThat(capability.supportedFireInterfaces()).containsExactly(ControllerFireInterface.DRY_CONTACT);
        assertThatThrownBy(() -> capability.supportedPowerLossModes().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void acceptsVerifiedOnlineOnlyControllerWithZeroOfflineEventCapacity() {
        ControllerAccessCapabilityVO capability = new ControllerAccessCapabilityVO("school-a", "controller-1",
                "model-1", "fw-1", "HTTPS_JSON", "IP", "OSDP", 1200, 0, 0L,
                EnumSet.of(ControllerPowerLossMode.POWER_FAILS_OPEN),
                EnumSet.of(ControllerFireInterface.DRY_CONTACT), null, "TLS_AES_256_GCM_SHA384", "AES-128",
                "capability-evidence-1", "approved-profile-1", true, true, true, true, true, true, false, true);

        assertThat(VALIDATOR.validate(capability)).isEmpty();
    }

    private static ControllerAccessCapabilityVO verifiedCapability(String masterSlaveGroupId,
            boolean firmwareConsistent) {
        return verifiedCapability(masterSlaveGroupId, firmwareConsistent,
                EnumSet.of(ControllerPowerLossMode.POWER_FAILS_OPEN, ControllerPowerLossMode.POWER_FAILS_SECURE),
                EnumSet.of(ControllerFireInterface.DRY_CONTACT, ControllerFireInterface.FIRE_SIGNAL_INPUT));
    }

    private static ControllerAccessCapabilityVO verifiedCapability(String masterSlaveGroupId,
            boolean firmwareConsistent, Set<ControllerPowerLossMode> powerModes,
            Set<ControllerFireInterface> fireInterfaces) {
        return new ControllerAccessCapabilityVO("school-a", "controller-1", "model-1", "fw-1", "HTTPS_JSON",
                "IP", "OSDP", 1200, 12000, 3600L, powerModes, fireInterfaces, masterSlaveGroupId,
                "TLS_AES_256_GCM_SHA384", "AES-128", "capability-evidence-1", "approved-profile-1",
                true, true, true, true, firmwareConsistent, true, false, true);
    }
}
