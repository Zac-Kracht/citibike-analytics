package com.citibike.api.model.entity;

import java.time.Instant;
import java.time.LocalDate;

public record TopDestinationsSnapshotMetadata(
    String snapshotId,
    LocalDate windowStart,
    LocalDate windowEnd,
    Instant generatedAt
) {}
