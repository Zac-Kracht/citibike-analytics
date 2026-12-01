package com.citibike.api.service;

import com.citibike.api.model.dto.TopDestinationsDTO;

public interface TopDestinationsService {
    TopDestinationsDTO getTopDestinations(String stationId, int limit);
}
