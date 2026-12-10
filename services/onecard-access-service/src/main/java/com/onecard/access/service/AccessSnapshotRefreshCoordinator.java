package com.onecard.access.service;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;

@Service
public class AccessSnapshotRefreshCoordinator {

    private final AccessSnapshotRefreshMapper refreshMapper;
    private final AccessDoorPolicyMapper doorPolicyMapper;
    private final AccessSnapshotDeliveryService deliveryService;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public AccessSnapshotRefreshCoordinator(AccessSnapshotRefreshMapper refreshMapper,
            AccessDoorPolicyMapper doorPolicyMapper, AccessSnapshotDeliveryService deliveryService,
            Clock clock, DataSourceTransactionManager transactionManager) {
        this.refreshMapper = refreshMapper;
        this.doorPolicyMapper = doorPolicyMapper;
        this.deliveryService = deliveryService;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public int processBatch(int limit) {
        return transactions.execute(status -> {
            Instant changedAt = now();
            List<AccessSnapshotRefreshMapper.RefreshRequest> requests = refreshMapper.findPendingForUpdate(limit);
            for (AccessSnapshotRefreshMapper.RefreshRequest request : requests) {
                List<DoorAsset> assets = doorPolicyMapper.findApprovedAssetsForScope(request.tenantId(),
                        request.scopeRef());
                for (DoorAsset asset : assets) {
                    if (doorPolicyMapper.hasPublishedPolicy(request.tenantId(), asset.doorType(),
                            asset.securityZone())) {
                        String key = refreshKey(request, asset.doorId());
                        deliveryService.queueForDoor(request.tenantId(), asset.doorId(), key,
                                "system:personnel-permission-refresh");
                    }
                }
                refreshMapper.markProcessed(request, changedAt);
            }
            return requests.size();
        });
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String refreshKey(AccessSnapshotRefreshMapper.RefreshRequest request, String doorId) {
        return "refresh-" + shortHash(request.tenantId() + "\n" + request.scopeRef()) + "-"
                + request.requestedRevision() + "-" + shortHash(doorId);
    }

    private static String shortHash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)), 0, 8);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Snapshot refresh idempotency hash is unavailable", exception);
        }
    }
}
