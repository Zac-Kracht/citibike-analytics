package com.citibike.api.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.citibike.api.model.dto.TopDestinationsDTO;
import com.citibike.api.model.entity.TopDestinationRecord;
import com.citibike.api.model.entity.TopDestinationsSnapshotMetadata;
import com.citibike.api.repository.TopDestinationsRepository;


@ExtendWith(MockitoExtension.class)
public class TopDestinationsServiceImplTest {

    @Mock
    private TopDestinationsRepository topDestinationsRepository;

    @InjectMocks
    private TopDestinationsServiceImpl subject;

    @Test
    @DisplayName(
        "getTopDestinations should return a valid response body when the top destinations "
            + "retrieval is successful"
    )
    void getTopDestinations_validDestinationsRetrieval_returnsSuccessResponse() {
        String stationId = "station-123";
        LocalDate windowStart = LocalDate.parse("2026-07-01");
        LocalDate windowEnd = LocalDate.parse("2026-10-01");
        Instant generatedAt = Instant.parse("2026-10-15T06:12:00Z");
        String snapshotId = "2026-10-15T06:12:00.123Z";
        TopDestinationsSnapshotMetadata metadata = new TopDestinationsSnapshotMetadata(
            snapshotId,
            windowStart,
            windowEnd,
            generatedAt
        );
        List<TopDestinationRecord> records = List.of(
            new TopDestinationRecord(1, "station-456", "First Destination", 1240),
            new TopDestinationRecord(2, "station-789", "Second Destination", 1067)
        );
        when(topDestinationsRepository.findCurrentSnapshotMetadata(stationId))
            .thenReturn(Optional.of(metadata));
        when(topDestinationsRepository.findTopDestinations(stationId, snapshotId, 2))
            .thenReturn(records);

        TopDestinationsDTO result = subject.getTopDestinations(stationId, 2);

        assertEquals(stationId, result.stationId());
        assertEquals(windowStart, result.windowStart());
        assertEquals(windowEnd, result.windowEnd());
        assertEquals(generatedAt, result.generatedAt());
        assertEquals(2, result.destinations().size());
        assertEquals(1, result.destinations().get(0).rank());
        assertEquals("station-456", result.destinations().get(0).destinationStationId());
        assertEquals(
            "First Destination",
            result.destinations().get(0).destinationStationName()
        );
        assertEquals(1240, result.destinations().get(0).tripCount());
        verify(topDestinationsRepository).findCurrentSnapshotMetadata(stationId);
        verify(topDestinationsRepository).findTopDestinations(stationId, snapshotId, 2);
    }

    @Test
    @DisplayName(
        "getTopDestinations should throw an exception when the input stationId is blank or empty"
    )
    void getTopDestinations_emptyStationId_throwsResponseStatusException() {
        ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> subject.getTopDestinations("", 5)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    @DisplayName(
        "getTopDestinations should throw an exception when the input limit is out of range"
    )
    void getTopDestinations_invalidLimit_throwsResponseStatusException() {
        ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> subject.getTopDestinations("station-123", 6)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    @DisplayName(
        "getTopDestinations should return an empty response when there is no Snapshot Metadata "
            + "found"
    )
    void getTopDestinations_emptySnapshotMetadata_returnsEmptyResponse() {
        String stationId = "station-123";
        when(topDestinationsRepository.findCurrentSnapshotMetadata(stationId))
            .thenReturn(Optional.empty());

        TopDestinationsDTO result = subject.getTopDestinations(stationId, 5);

        assertEquals(stationId, result.stationId());
        assertNull(result.windowStart());
        assertNull(result.windowEnd());
        assertNull(result.generatedAt());
        assertTrue(result.destinations().isEmpty());
        verify(topDestinationsRepository).findCurrentSnapshotMetadata(stationId);
    }
    
}
