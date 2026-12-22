package com.onecard.access.vo;

import java.time.Instant;

public record AccessOverviewVO(Instant occurredFrom, Instant occurredTo, long totalDoors, long activeDoors,
        long retiredDoors, long acceptedEvents, long deniedEvents) {
}
