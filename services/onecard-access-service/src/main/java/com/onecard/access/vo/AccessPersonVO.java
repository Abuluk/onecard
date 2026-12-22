package com.onecard.access.vo;

public record AccessPersonVO(
        String personId,
        String sourceSystem,
        String displayName,
        String departmentCode,
        String personnelType,
        String employmentStatus,
        String status,
        long cardCount,
        long activeCardCount) {
}
