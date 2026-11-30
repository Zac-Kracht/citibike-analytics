package com.citibike.api.service.impl;

import com.citibike.api.model.dto.DestinationDTO;
import com.citibike.api.model.dto.TopDestinationsDTO;
import com.citibike.api.model.entity.TopDestinationsSnapshotMetadata;
import com.citibike.api.repository.TopDestinationsRepository;
import com.citibike.api.service.TopDestinationsService;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class TopDestinationsServiceImpl implements TopDestinationsService {

    private static final int MAX_DESTINATIONS_LIMIT = 5;

    private final TopDestinationsRepository topDestinationsRepository;

    @Override
    public TopDestinationsDTO getTopDestinations(String stationId, int limit) {
        if (stationId == null || stationId.isBlank()) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "stationId must not be blank"
            );
        }
        if (limit < 1 || limit > MAX_DESTINATIONS_LIMIT) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "limit must be between 1 and " + MAX_DESTINATIONS_LIMIT
            );
        }

        Optional<TopDestinationsSnapshotMetadata> metadata =
            topDestinationsRepository.findCurrentSnapshotMetadata(stationId);
        if (metadata.isEmpty()) {
            return new TopDestinationsDTO(stationId, null, null, null, List.of());
        }

        TopDestinationsSnapshotMetadata snapshot = metadata.orElseThrow();
        List<DestinationDTO> destinations = topDestinationsRepository
            .findTopDestinations(stationId, snapshot.snapshotId(), limit)
            .stream()
            .map(destination -> new DestinationDTO(
                destination.rank(),
                destination.destinationStationId(),
                destination.destinationStationName(),
                destination.tripCount()
            ))
            .toList();

        return new TopDestinationsDTO(
            stationId,
            snapshot.windowStart(),
            snapshot.windowEnd(),
            snapshot.generatedAt(),
            destinations
        );
    }
}
