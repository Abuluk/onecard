package com.onecard.access.service;

public record AccessSnapshotVersion(String tenantId, String scopeRef, long version, String contentDigest) {

    public AccessSnapshotVersion {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("Tenant ID is required");
        }
        if (scopeRef == null || scopeRef.isBlank()) {
            throw new IllegalArgumentException("Snapshot scope is required");
        }
        if (version < 1) {
            throw new IllegalArgumentException("Snapshot version must be positive");
        }
        if (contentDigest == null || !contentDigest.matches("^[a-f0-9]{64}$")) {
            throw new IllegalArgumentException("Snapshot content digest must be a SHA-256 hex value");
        }
    }
}
