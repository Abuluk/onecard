package com.onecard.access.service;

import com.onecard.access.entity.AccessSnapshotDeliveryAuditEvent;
import com.onecard.access.mapper.AccessSnapshotDeliveryAuditMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

@Service
public class AccessSnapshotDeliveryAuditVerifier {

    private final AccessSnapshotDeliveryAuditMapper mapper;

    public AccessSnapshotDeliveryAuditVerifier(AccessSnapshotDeliveryAuditMapper mapper) {
        this.mapper = mapper;
    }

    public Verification verify(String tenantId, String doorId) {
        List<AccessSnapshotDeliveryAuditEvent> events = mapper.findForVerification(tenantId, doorId);
        String previousHash = null;
        long expectedSequence = 1;
        for (AccessSnapshotDeliveryAuditEvent event : events) {
            if (event.sequence() != expectedSequence
                    || !Objects.equals(event.previousHash(), previousHash)
                    || !Objects.equals(event.payloadHash(), AccessSnapshotDeliveryAuditService
                            .payloadHash(event.payloadJson()))
                    || !Objects.equals(event.eventHash(), AccessSnapshotDeliveryAuditService.eventHash(event))) {
                return new Verification(false, events.size(), expectedSequence - 1, previousHash);
            }
            previousHash = event.eventHash();
            expectedSequence++;
        }
        return new Verification(true, events.size(), expectedSequence - 1, previousHash);
    }

    public record Verification(boolean valid, int eventCount, long verifiedSequence, String lastEventHash) {
    }
}
