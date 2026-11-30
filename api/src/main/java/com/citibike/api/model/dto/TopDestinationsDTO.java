package com.citibike.api.model.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record TopDestinationsDTO(
    String stationId,
    LocalDate windowStart,
    LocalDate windowEnd,
    Instant generatedAt,
    List<DestinationDTO> destinations
) {
    public TopDestinationsDTO {
        destinations = List.copyOf(destinations);
    }
}
