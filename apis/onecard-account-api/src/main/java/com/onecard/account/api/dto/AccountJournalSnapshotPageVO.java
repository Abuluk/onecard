package com.onecard.account.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AccountJournalSnapshotPageVO(
        List<AccountJournalSnapshotVO> items,
        Instant nextCreatedAt,
        UUID nextJournalId,
        boolean hasMore,
        Instant snapshotAt,
        Instant completeThrough,
        boolean complete) {

    public AccountJournalSnapshotPageVO {
        items = List.copyOf(items);
    }
}
