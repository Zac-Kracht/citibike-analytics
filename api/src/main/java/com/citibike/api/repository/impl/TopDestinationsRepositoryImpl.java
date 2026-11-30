package com.citibike.api.repository.impl;

import com.citibike.api.model.entity.TopDestinationRecord;
import com.citibike.api.model.entity.TopDestinationsSnapshotMetadata;
import com.citibike.api.repository.TopDestinationsRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

@Repository
public class TopDestinationsRepositoryImpl implements TopDestinationsRepository {

    private static final String PARTITION_KEY = "PK";
    private static final String SORT_KEY = "SK";
    private static final String METADATA_SORT_KEY = "SNAPSHOT#CURRENT";
    private static final String DESTINATION_SORT_KEY_PREFIX = "DESTINATION#";

    private final DynamoDbClient dynamoDbClient;
    private final String tableName;

    public TopDestinationsRepositoryImpl(
        DynamoDbClient dynamoDbClient,
        @Value("${aws.dynamodb.top-destinations-table-name}") String tableName
    ) {
        this.dynamoDbClient = dynamoDbClient;
        this.tableName = tableName;
    }

    @Override
    public Optional<TopDestinationsSnapshotMetadata> findCurrentSnapshotMetadata(String stationId) {
        Map<String, AttributeValue> item = dynamoDbClient.getItem(GetItemRequest.builder()
            .tableName(tableName)
            .key(key(stationId, METADATA_SORT_KEY))
            .projectionExpression("snapshot_id, window_start, window_end, generated_at")
            .consistentRead(true)
            .build()).item();

        if (item == null || item.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new TopDestinationsSnapshotMetadata(
            stringAttribute(item, "snapshot_id"),
            LocalDate.parse(stringAttribute(item, "window_start")),
            LocalDate.parse(stringAttribute(item, "window_end")),
            Instant.parse(stringAttribute(item, "generated_at"))
        ));
    }

    @Override
    public List<TopDestinationRecord> findTopDestinations(
        String stationId,
        String snapshotId,
        int limit
    ) {
        QueryRequest request = QueryRequest.builder()
            .tableName(tableName)
            .keyConditionExpression("#pk = :pk AND begins_with(#sk, :destinationPrefix)")
            .expressionAttributeValues(Map.of(
                ":pk", stringValue(snapshotPartitionKey(stationId, snapshotId)),
                ":destinationPrefix", stringValue(DESTINATION_SORT_KEY_PREFIX)
            ))
            .scanIndexForward(true)
            .limit(limit)
            .projectionExpression(
                "#rank, destination_station_id, destination_station_name, trip_count"
            )
            .expressionAttributeNames(Map.of(
                "#pk", PARTITION_KEY,
                "#sk", SORT_KEY,
                "#rank", "rank"
            ))
            .consistentRead(true)
            .build();

        return dynamoDbClient.query(request).items().stream()
            .map(this::toDestinationRecord)
            .toList();
    }

    private TopDestinationRecord toDestinationRecord(Map<String, AttributeValue> item) {
        return new TopDestinationRecord(
            numberAttribute(item, "rank").intValue(),
            stringAttribute(item, "destination_station_id"),
            stringAttribute(item, "destination_station_name"),
            numberAttribute(item, "trip_count").longValue()
        );
    }

    private Map<String, AttributeValue> key(String stationId, String sortKey) {
        return Map.of(
            PARTITION_KEY, stringValue(partitionKey(stationId)),
            SORT_KEY, stringValue(sortKey)
        );
    }

    private String partitionKey(String stationId) {
        return "STATION#" + stationId;
    }

    private String snapshotPartitionKey(String stationId, String snapshotId) {
        return partitionKey(stationId) + "#SNAPSHOT#" + snapshotId;
    }

    private AttributeValue stringValue(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private String stringAttribute(Map<String, AttributeValue> item, String name) {
        AttributeValue value = item.get(name);
        if (value == null || value.s() == null) {
            throw new IllegalStateException(
                "Missing string attribute '" + name + "' in " + tableName
            );
        }
        return value.s();
    }

    private BigDecimal numberAttribute(Map<String, AttributeValue> item, String name) {
        AttributeValue value = item.get(name);
        if (value == null || value.n() == null) {
            throw new IllegalStateException(
                "Missing numeric attribute '" + name + "' in " + tableName
            );
        }
        return new BigDecimal(value.n());
    }
}
