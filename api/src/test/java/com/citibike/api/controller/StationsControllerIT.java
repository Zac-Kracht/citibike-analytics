package com.citibike.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.citibike.api.model.dto.StationsResponseDTO;
import com.citibike.api.model.dto.TopDestinationsDTO;
import com.citibike.api.model.entity.LiveStation;
import com.citibike.api.service.cache.StationsCacheScheduler;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.DeleteTableRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
public class StationsControllerIT {

    private static final int DYNAMODB_PORT = 8000;
    private static final String LIVE_STATIONS_TABLE = "live-stations-test";
    private static final String TOP_DESTINATIONS_TABLE = "top-destinations-test";
    
    @Container
    static GenericContainer<?> dynamoDb = new GenericContainer<>("amazon/dynamodb-local:latest")
            .withExposedPorts(DYNAMODB_PORT);

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        String endpoint = String.format("http://%s:%d", dynamoDb.getHost(), dynamoDb.getMappedPort(8000));
        
        registry.add("aws.dynamodb.endpoint-override", () -> endpoint);
        registry.add("aws.dynamodb.table-name", () -> LIVE_STATIONS_TABLE);
        registry.add("aws.dynamodb.top-destinations-table-name", () -> TOP_DESTINATIONS_TABLE);
        registry.add("aws.region", () -> "us-east-1");
        registry.add("aws.access-key-id", () -> "test-key");
        registry.add("aws.secret-access-key", () -> "test-secret");
    }

    @Autowired
    private DynamoDbClient dynamoDbClient;

    @Autowired
    private TestRestTemplate restTemplate;

    @MockitoBean
    private StationsCacheScheduler scheduler;

    private DynamoDbTable<LiveStation> stationsTable;

    @BeforeEach
    void setUp() {
        DynamoDbEnhancedClient enhancedClient = DynamoDbEnhancedClient.builder()
                .dynamoDbClient(dynamoDbClient)
                .build();
        
        stationsTable = enhancedClient.table(LIVE_STATIONS_TABLE, TableSchema.fromBean(LiveStation.class));

        // Recreate both tables before each test to guarantee a pristine database state
        deleteTableIfExists(LIVE_STATIONS_TABLE);
        createLiveStationsTable();
        deleteTableIfExists(TOP_DESTINATIONS_TABLE);
        createTopDestinationsTable();
    }

    private void createLiveStationsTable() {
        stationsTable.createTable();
    }

    private void createTopDestinationsTable() {
        dynamoDbClient.createTable(CreateTableRequest.builder()
            .tableName(TOP_DESTINATIONS_TABLE)
            .keySchema(
                KeySchemaElement.builder()
                    .attributeName("PK")
                    .keyType(KeyType.HASH)
                    .build(),
                KeySchemaElement.builder()
                    .attributeName("SK")
                    .keyType(KeyType.RANGE)
                    .build()
            )
            .attributeDefinitions(
                AttributeDefinition.builder()
                    .attributeName("PK")
                    .attributeType(ScalarAttributeType.S)
                    .build(),
                AttributeDefinition.builder()
                    .attributeName("SK")
                    .attributeType(ScalarAttributeType.S)
                    .build()
            )
            .billingMode(BillingMode.PAY_PER_REQUEST)
            .build());
    }

    private void deleteTableIfExists(String tableName) {
        try {
            dynamoDbClient.deleteTable(DeleteTableRequest.builder()
                    .tableName(tableName)
                    .build());
        } catch (ResourceNotFoundException e) {
            // Ignored if table does not yet exist
        }
    }

    @Test
    @DisplayName("GET /api/v1/stations request should successfully fetch records from containerized DynamoDB")
    void getStations_IntegrationTest() {
        LiveStation station = new LiveStation();
        station.setStationId("station-101");
        station.setStationName("Grand Central Station");
        stationsTable.putItem(station);

        ResponseEntity<List<StationsResponseDTO>> response = restTemplate.exchange(
            "/api/v1/stations", 
            HttpMethod.GET,
            null,
            new ParameterizedTypeReference<List<StationsResponseDTO>>() {}
        );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(1, response.getBody().size());
        assertEquals("station-101", response.getBody().get(0).getStationId());
    }

    @Test
    @DisplayName("GET top-destinations should return results from DynamoDB")
    void getTopDestinations_IntegrationTest() {
        String stationId = "station-101";
        String snapshotId = "2026-10-15T06:12:00.123Z";
        putItem(item(
            "STATION#" + stationId,
            "SNAPSHOT#CURRENT",
            Map.of(
                "snapshot_id", stringAttribute(snapshotId),
                "window_start", stringAttribute("2026-07-01"),
                "window_end", stringAttribute("2026-10-01"),
                "generated_at", stringAttribute("2026-10-15T06:12:00Z")
            )
        ));
        putItem(item(
            "STATION#" + stationId + "#SNAPSHOT#" + snapshotId,
            "DESTINATION#01",
            Map.of(
                "rank", numberAttribute("1"),
                "destination_station_id", stringAttribute("station-202"),
                "destination_station_name", stringAttribute("Grand Central Station"),
                "trip_count", numberAttribute("1240")
            )
        ));
        putItem(item(
            "STATION#" + stationId + "#SNAPSHOT#" + snapshotId,
            "DESTINATION#02",
            Map.of(
                "rank", numberAttribute("2"),
                "destination_station_id", stringAttribute("station-303"),
                "destination_station_name", stringAttribute("Bryant Park"),
                "trip_count", numberAttribute("1067")
            )
        ));

        ResponseEntity<TopDestinationsDTO> response = restTemplate.getForEntity(
            "/api/v1/stations/{stationId}/top-destinations?limit=1",
            TopDestinationsDTO.class,
            stationId
        );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(stationId, response.getBody().stationId());
        assertEquals(LocalDate.parse("2026-07-01"), response.getBody().windowStart());
        assertEquals(LocalDate.parse("2026-10-01"), response.getBody().windowEnd());
        assertEquals(1, response.getBody().destinations().size());
        assertEquals(
            "station-202",
            response.getBody().destinations().get(0).destinationStationId()
        );
        assertEquals(
            "Grand Central Station",
            response.getBody().destinations().get(0).destinationStationName()
        );
        assertEquals(1240, response.getBody().destinations().get(0).tripCount());
    }

    private void putItem(Map<String, AttributeValue> item) {
        dynamoDbClient.putItem(PutItemRequest.builder()
            .tableName(TOP_DESTINATIONS_TABLE)
            .item(item)
            .build());
    }

    private Map<String, AttributeValue> item(
        String partitionKey,
        String sortKey,
        Map<String, AttributeValue> attributes
    ) {
        Map<String, AttributeValue> item = new HashMap<>(attributes);
        item.put("PK", stringAttribute(partitionKey));
        item.put("SK", stringAttribute(sortKey));
        return item;
    }

    private AttributeValue stringAttribute(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private AttributeValue numberAttribute(String value) {
        return AttributeValue.builder().n(value).build();
    }
}
