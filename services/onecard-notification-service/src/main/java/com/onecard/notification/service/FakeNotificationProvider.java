package com.onecard.notification.service;

import com.onecard.notification.api.dto.NotificationChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

public class FakeNotificationProvider implements NotificationProvider {
    private final NotificationChannel channel;
    private final Outcome outcome;

    public FakeNotificationProvider(NotificationChannel channel, Outcome outcome) {
        this.channel = Objects.requireNonNull(channel);
        this.outcome = Objects.requireNonNull(outcome);
    }

    @Override
    public NotificationChannel channel() {
        return channel;
    }

    @Override
    public NotificationProviderResult send(NotificationProviderRequest request) {
        return switch (outcome) {
            case SUCCESS -> new NotificationProviderResult(NotificationProviderResult.Outcome.SUCCESS, "ACCEPTED", null,
                    digest(request.requestDigest()));
            case TEMPORARY_FAILURE -> new NotificationProviderResult(NotificationProviderResult.Outcome.TEMPORARY_FAILURE,
                    "TEMPORARY_FAILURE", "PROVIDER_TIMEOUT", null);
            case RATE_LIMITED -> new NotificationProviderResult(NotificationProviderResult.Outcome.RATE_LIMITED,
                    "RATE_LIMITED", "PROVIDER_RATE_LIMIT", null);
            case PERMANENT_FAILURE -> new NotificationProviderResult(NotificationProviderResult.Outcome.PERMANENT_FAILURE,
                    "REJECTED", "PROVIDER_REJECTED", null);
            case UNKNOWN -> new NotificationProviderResult(NotificationProviderResult.Outcome.UNKNOWN, "UNKNOWN",
                    "PROVIDER_UNKNOWN", null);
        };
    }

    public enum Outcome {
        SUCCESS,
        TEMPORARY_FAILURE,
        RATE_LIMITED,
        PERMANENT_FAILURE,
        UNKNOWN
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
