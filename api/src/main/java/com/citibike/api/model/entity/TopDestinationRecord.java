package com.citibike.api.model.entity;

public record TopDestinationRecord(
    int rank,
    String destinationStationId,
    String destinationStationName,
    long tripCount
) {}
