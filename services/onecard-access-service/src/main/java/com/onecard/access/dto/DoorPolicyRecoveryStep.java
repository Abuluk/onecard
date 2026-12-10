package com.onecard.access.dto;

public enum DoorPolicyRecoveryStep {
    SYNCHRONIZE_CLOCK,
    APPLY_ACCESS_SNAPSHOT,
    APPLY_CREDENTIAL_SNAPSHOT,
    APPLY_CONSUMPTION_SNAPSHOT,
    UPLOAD_EVENTS
}
