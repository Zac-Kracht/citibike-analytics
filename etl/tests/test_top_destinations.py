from datetime import date, datetime

from pyspark.sql.types import (
    StringType,
    StructField,
    StructType,
    TimestampType,
)

from src.citibike_etl.transformations.top_destinations import (
    build_station_mapping,
    calculate_top_destinations,
    filter_trips_to_months,
    get_last_three_complete_months,
    get_month_window,
)


def test_get_last_three_complete_months_uses_previous_calendar_months():
    assert get_last_three_complete_months(date(2026, 12, 10)) == [
        (2026, 11),
        (2026, 10),
        (2026, 9),
    ]


def test_get_last_three_complete_months_handles_year_boundary():
    assert get_last_three_complete_months(date(2027, 1, 1)) == [
        (2026, 12),
        (2026, 11),
        (2026, 10),
    ]


def test_get_month_window_returns_start_inclusive_and_end_exclusive():
    months = [(2026, 11), (2026, 10), (2026, 9)]

    assert get_month_window(months) == (date(2026, 9, 1), date(2026, 12, 1))


def test_filter_trips_to_months_keeps_only_selected_partitions(spark):
    trips_df = spark.createDataFrame(
        [
            ("september", 2026, 9),
            ("october", 2026, 10),
            ("november", 2026, 11),
            ("december", 2026, 12),
            ("prior-year", 2025, 11),
        ],
        ["ride_id", "year", "month"],
    )

    actual = {
        row.ride_id
        for row in filter_trips_to_months(
            trips_df,
            [(2026, 11), (2026, 10), (2026, 9)],
        ).collect()
    }

    assert actual == {"september", "october", "november"}


def test_build_station_mapping_uses_latest_gbfs_record_for_short_name(spark):
    station_info_schema = StructType([
        StructField("station_id", StringType(), True),
        StructField("short_name", StringType(), True),
        StructField("station_name", StringType(), True),
        StructField("snapshot_timestamp", TimestampType(), True),
    ])
    station_info_df = spark.createDataFrame(
        [
            (
                "old-station-id",
                " 5506.14 ",
                "Old Name",
                datetime(2026, 10, 1, 12, 0),
            ),
            (
                "current-station-id",
                "5506.14",
                "Current Name",
                datetime(2026, 11, 1, 12, 0),
            ),
        ],
        station_info_schema,
    )

    actual = build_station_mapping(station_info_df).collect()

    assert len(actual) == 1
    assert actual[0].trip_station_id == "5506.14"
    assert actual[0].station_id == "current-station-id"
    assert actual[0].station_name == "Current Name"


def test_calculate_top_destinations_excludes_self_trips_and_ranks_deterministically(spark):
    snapshot_time = datetime(2026, 11, 1, 12, 0)
    mapping_schema = StructType([
        StructField("trip_station_id", StringType(), False),
        StructField("station_id", StringType(), False),
        StructField("station_name", StringType(), True),
        StructField("snapshot_timestamp", TimestampType(), True),
    ])
    station_mapping_df = spark.createDataFrame(
        [
            ("A", "station-A", "Station A", snapshot_time),
            ("B", "station-B", "Station B", snapshot_time),
            ("C", "station-C", "Station C", snapshot_time),
            ("D", "station-D", "Station D", snapshot_time),
        ],
        mapping_schema,
    )
    trips_df = spark.createDataFrame(
        [
            ("ride-1", "A", "B"),
            ("ride-1", "A", "B"),  # Duplicate source row must not inflate the count.
            ("ride-2", "A", "B"),
            ("ride-3", "A", "C"),
            ("ride-4", "A", "D"),
            ("ride-5", "A", "A"),  # Self-trip is excluded.
            ("ride-6", "C", "C"),  # Still marks C as processed, with no destinations.
            ("ride-7", "C", "unknown"),
        ],
        ["ride_id", "start_station_id", "end_station_id"],
    )

    processed_stations_df, destinations_df = calculate_top_destinations(
        trips_df,
        station_mapping_df,
        limit=2,
    )

    processed_station_ids = {
        row.origin_station_id for row in processed_stations_df.collect()
    }
    ranked_destinations = sorted(
        (
            row.origin_station_id,
            row.rank,
            row.destination_station_id,
            row.destination_station_name,
            row.trip_count,
        )
        for row in destinations_df.collect()
    )

    assert processed_station_ids == {"station-A", "station-C"}
    assert ranked_destinations == [
        ("station-A", 1, "station-B", "Station B", 2),
        ("station-A", 2, "station-C", "Station C", 1),
    ]
