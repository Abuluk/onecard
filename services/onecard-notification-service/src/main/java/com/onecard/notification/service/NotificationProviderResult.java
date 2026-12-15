package com.onecard.notification.service;

public record NotificationProviderResult(Outcome outcome, String providerOutcome, String failureCode,
        String responseDigest) {
    public enum Outcome {
        SUCCESS,
        TEMPORARY_FAILURE,
        RATE_LIMITED,
        PERMANENT_FAILURE,
        UNKNOWN
    }
}
