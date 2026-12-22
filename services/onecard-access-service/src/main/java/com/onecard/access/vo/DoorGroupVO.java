package com.onecard.access.vo;

import java.util.List;

public record DoorGroupVO(
        String groupId,
        String tenantId,
        String name,
        String building,
        String policyRef,
        String accessHours,
        String status,
        long doorCount,
        long memberCount,
        List<String> doorIds,
        List<String> memberIds) {
    public DoorGroupVO {
        doorIds = List.copyOf(doorIds == null ? List.of() : doorIds);
        memberIds = List.copyOf(memberIds == null ? List.of() : memberIds);
    }
}
