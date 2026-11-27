package com.onecard.device.security;

import java.time.Instant;
import java.util.UUID;

public record VerifiedDeviceMessage(UUID messageId, long localSeqNo, Instant issuedAt, String nonce, String bodyDigest) {
}
