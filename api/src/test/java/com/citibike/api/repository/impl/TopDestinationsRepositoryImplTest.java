package com.citibike.api.repository.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.citibike.api.model.entity.TopDestinationRecord;
import com.citibike.api.model.entity.TopDestinationsSnapshotMetadata;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

@ExtendWith(MockitoExtension.class)
public class TopDestinationsRepositoryImplTest {

    private static final String TABLE_NAME = "test-top-destinations-table";
    private static final String STATION_ID = "station-123";
    private static final String SNAPSHOT_ID = "2026-10-15T06:12:00.123Z";

    @Mock
    private DynamoDbClient dynamoDbClient;

    private TopDestinationsRepositoryImpl subject;

    @BeforeEach
    void setUp() {
        subject = new TopDestinationsRepositoryImpl(dynamoDbClient, TABLE_NAME);
    }

    @Test
    @DisplayName("findCurrentSnapshotMetadata should return metadata when found in DynamoDB")
    void findCurrentSnapshotMetadata_SuccessfulGet_ReturnsMetadata() {
        Map<String, AttributeValue> metadataItem = Map.of(
            "snapshot_id", stringAttribute(SNAPSHOT_ID),
            "window_start", stringAttribute("2026-07-01"),
            "window_end", stringAttribute("2026-10-01"),
            "generated_at", stringAttribute("2026-10-15T06:12:00Z")
        );
        when(dynamoDbClient.getItem(any(GetItemRequest.class)))
            .thenReturn(GetItemResponse.builder().item(metadataItem).build());

        Optional<TopDestinationsSnapshotMetadata> result =
            subject.findCurrentSnapshotMetadata(STATION_ID);

        assertTrue(result.isPresent());
        assertEquals(SNAPSHOT_ID, result.orElseThrow().snapshotId());
        assertEquals(LocalDate.parse("2026-07-01"), result.orElseThrow().windowStart());
        assertEquals(LocalDate.parse("2026-10-01"), result.orElseThrow().windowEnd());
        assertEquals(
            Instant.parse("2026-10-15T06:12:00Z"),
            result.orElseThrow().generatedAt()
        );

        ArgumentCaptor<GetItemRequest> requestCaptor =
            ArgumentCaptor.forClass(GetItemRequest.class);
        verify(dynamoDbClient).getItem(requestCaptor.capture());
        GetItemRequest request = requestCaptor.getValue();
        assertEquals(TABLE_NAME, request.tableName());
        assertEquals("STATION#" + STATION_ID, request.key().get("PK").s());
        assertEquals("SNAPSHOT#CURRENT", request.key().get("SK").s());
        assertTrue(request.consistentRead());
        assertEquals(
            "snapshot_id, window_start, window_end, generated_at",
            request.projectionExpression()
        );
    }

    @Test
    @DisplayName("findCurrentSnapshotMetadata should return empty when metadata is missing")
    void findCurrentSnapshotMetadata_EmptyGet_ReturnsEmpty() {
        when(dynamoDbClient.getItem(any(GetItemRequest.class)))
            .thenReturn(GetItemResponse.builder().item(Map.of()).build());

        Optional<TopDestinationsSnapshotMetadata> result =
            subject.findCurrentSnapshotMetadata(STATION_ID);

        assertTrue(result.isEmpty());
        verify(dynamoDbClient).getItem(any(GetItemRequest.class));
    }

    @Test
    @DisplayName("findTopDestinations should return ranked destinations from DynamoDB")
    void findTopDestinations_SuccessfulQuery_ReturnsDestinations() {
        List<Map<String, AttributeValue>> items = List.of(
            destinationItem("1", "station-456", "First Destination", "1240"),
            destinationItem("2", "station-789", "Second Destination", "1067")
        );
        when(dynamoDbClient.query(any(QueryRequest.class)))
            .thenReturn(QueryResponse.builder().items(items).build());

        List<TopDestinationRecord> result = subject.findTopDestinations(
            STATION_ID,
            SNAPSHOT_ID,
            2
        );

        assertEquals(2, result.size());
        assertEquals(
            new TopDestinationRecord(1, "station-456", "First Destination", 1240),
            result.get(0)
        );
        assertEquals(
            new TopDestinationRecord(2, "station-789", "Second Destination", 1067),
            result.get(1)
        );

        ArgumentCaptor<QueryRequest> requestCaptor =
            ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamoDbClient).query(requestCaptor.capture());
        QueryRequest request = requestCaptor.getValue();
        assertEquals(TABLE_NAME, request.tableName());
        assertEquals(2, request.limit());
        assertTrue(request.scanIndexForward());
        assertTrue(request.consistentRead());
        assertEquals(
            "#pk = :pk AND begins_with(#sk, :destinationPrefix)",
            request.keyConditionExpression()
        );
        assertEquals("PK", request.expressionAttributeNames().get("#pk"));
        assertEquals("SK", request.expressionAttributeNames().get("#sk"));
        assertEquals(
            "STATION#" + STATION_ID + "#SNAPSHOT#" + SNAPSHOT_ID,
            request.expressionAttributeValues().get(":pk").s()
        );
        assertEquals(
            "DESTINATION#",
            request.expressionAttributeValues().get(":destinationPrefix").s()
        );
    }

    @Test
    @DisplayName("findTopDestinations should return an empty list when no destinations are found")
    void findTopDestinations_EmptyQuery_ReturnsEmptyList() {
        when(dynamoDbClient.query(any(QueryRequest.class)))
            .thenReturn(QueryResponse.builder().items(List.of()).build());

        List<TopDestinationRecord> result = subject.findTopDestinations(
            STATION_ID,
            SNAPSHOT_ID,
            5
        );

        assertTrue(result.isEmpty());
        verify(dynamoDbClient).query(any(QueryRequest.class));
    }

    private Map<String, AttributeValue> destinationItem(
        String rank,
        String stationId,
        String stationName,
        String tripCount
    ) {
        return Map.of(
            "rank", numberAttribute(rank),
            "destination_station_id", stringAttribute(stationId),
            "destination_station_name", stringAttribute(stationName),
            "trip_count", numberAttribute(tripCount)
        );
    }

    private AttributeValue stringAttribute(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private AttributeValue numberAttribute(String value) {
        return AttributeValue.builder().n(value).build();
    }
}
