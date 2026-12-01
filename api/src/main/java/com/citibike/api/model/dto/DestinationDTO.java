package com.citibike.api.model.dto;

public record DestinationDTO(
    int rank,
    String destinationStationId,
    String destinationStationName,
    long tripCount
) {}
