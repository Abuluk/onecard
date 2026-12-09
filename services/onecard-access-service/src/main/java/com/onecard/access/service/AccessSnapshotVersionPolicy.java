package com.onecard.access.service;

import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public final class AccessSnapshotVersionPolicy {

    public Decision compare(AccessSnapshotVersion current, AccessSnapshotVersion candidate) {
        Objects.requireNonNull(candidate);
        if (current == null) {
            return Decision.APPLY;
        }
        if (!current.tenantId().equals(candidate.tenantId())
                || !current.scopeRef().equals(candidate.scopeRef())) {
            throw new IllegalArgumentException("Snapshot versions must use the same tenant and scope");
        }
        if (candidate.version() < current.version()) {
            return Decision.STALE;
        }
        if (candidate.version() > current.version()) {
            return Decision.APPLY;
        }
        return current.contentDigest().equals(candidate.contentDigest())
                ? Decision.DUPLICATE
                : Decision.CONFLICT;
    }

    public enum Decision {
        APPLY,
        DUPLICATE,
        STALE,
        CONFLICT
    }
}
