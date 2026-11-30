package com.citibike.api.repository;

import com.citibike.api.model.entity.TopDestinationRecord;
import com.citibike.api.model.entity.TopDestinationsSnapshotMetadata;
import java.util.List;
import java.util.Optional;

public interface TopDestinationsRepository {

    Optional<TopDestinationsSnapshotMetadata> findCurrentSnapshotMetadata(String stationId);
    List<TopDestinationRecord> findTopDestinations(String stationId, String snapshotId, int limit);
}
