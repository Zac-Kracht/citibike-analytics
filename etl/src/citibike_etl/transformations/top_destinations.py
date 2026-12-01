from datetime import date
from typing import Optional

from pyspark.sql import DataFrame, Window
from pyspark.sql.functions import (
    col,
    countDistinct,
    row_number,
    trim,
)


def get_last_three_complete_months(reference_date: Optional[date] = None) -> list[tuple[int, int]]:
    """Return the three complete calendar months preceding reference_date's month."""
    reference_date = reference_date or date.today()
    year = reference_date.year
    month = reference_date.month - 1
    if month == 0:
        year -= 1
        month = 12
    return get_three_months_ending_at(year, month)


def get_three_months_ending_at(year: int, month: int) -> list[tuple[int, int]]:
    """Return a month and the two preceding months, newest first."""
    months = []

    for _ in range(3):
        months.append((year, month))
        month -= 1
        if month == 0:
            month = 12
            year -= 1

    return months


def get_month_window(months: list[tuple[int, int]]) -> tuple[date, date]:
    """Return the inclusive start and exclusive end dates for selected months."""
    oldest_year, oldest_month = months[-1]
    newest_year, newest_month = months[0]
    end_year = newest_year + (1 if newest_month == 12 else 0)
    end_month = 1 if newest_month == 12 else newest_month + 1
    return date(oldest_year, oldest_month, 1), date(end_year, end_month, 1)


def filter_trips_to_months(trips_df: DataFrame, months: list[tuple[int, int]]) -> DataFrame:
    """Filter the partitioned Silver trips data to the requested year/month pairs."""
    month_conditions = [
        (col("year") == year) & (col("month") == month)
        for year, month in months
    ]
    condition = month_conditions[0]
    for month_condition in month_conditions[1:]:
        condition = condition | month_condition
    return trips_df.filter(condition)


def build_station_mapping(station_info_df: DataFrame) -> DataFrame:
    """Map trip short names to current GBFS station IDs and names."""
    mapping_window = Window.partitionBy("trip_station_id").orderBy(
        col("snapshot_timestamp").desc_nulls_last(),
        col("station_id").asc(),
    )

    return (
        station_info_df.select(
            trim(col("short_name").cast("string")).alias("trip_station_id"),
            trim(col("station_id").cast("string")).alias("station_id"),
            trim(col("station_name").cast("string")).alias("station_name"),
            col("snapshot_timestamp"),
        )
        .dropna(subset=["trip_station_id", "station_id"])
        .filter((col("trip_station_id") != "") & (col("station_id") != ""))
        .withColumn("mapping_rank", row_number().over(mapping_window))
        .filter(col("mapping_rank") == 1)
        .drop("mapping_rank")
    )


def calculate_top_destinations(
    trips_df: DataFrame,
    station_mapping_df: DataFrame,
    limit: int = 5,
) -> tuple[DataFrame, DataFrame]:
    """Return processed origin stations and their ranked destination records.

    A station is considered processed if it appears as a mapped trip origin in the
    input window. Self-trips and trips with unmapped destinations do not contribute
    to destination counts, but the origin still appears in processed_stations so
    the caller can publish an empty current snapshot for it.
    """
    trip_ids = (
        trips_df.select(
            col("ride_id").cast("string").alias("ride_id"),
            trim(col("start_station_id").cast("string")).alias("start_trip_station_id"),
            trim(col("end_station_id").cast("string")).alias("end_trip_station_id"),
        )
        .dropna(subset=["ride_id", "start_trip_station_id", "end_trip_station_id"])
        .filter(
            (col("start_trip_station_id") != "")
            & (col("end_trip_station_id") != "")
        )
        .dropDuplicates(["ride_id"])
    )

    origins = station_mapping_df.select(
        col("trip_station_id").alias("start_trip_station_id"),
        col("station_id").alias("origin_station_id"),
    )
    destinations = station_mapping_df.select(
        col("trip_station_id").alias("end_trip_station_id"),
        col("station_id").alias("destination_station_id"),
    )

    trips_with_origin = trip_ids.join(origins, on="start_trip_station_id", how="inner")
    processed_stations = trips_with_origin.select("origin_station_id").distinct()

    trips_with_stations = (
        trips_with_origin
        .filter(col("start_trip_station_id") != col("end_trip_station_id"))
        .join(destinations, on="end_trip_station_id", how="inner")
        .filter(col("origin_station_id") != col("destination_station_id"))
    )

    destination_counts = trips_with_stations.groupBy(
        "origin_station_id",
        "destination_station_id",
    ).agg(countDistinct("ride_id").alias("trip_count"))

    station_names = station_mapping_df.select(
        col("station_id").alias("destination_station_id"),
        col("station_name").alias("destination_station_name"),
        col("snapshot_timestamp"),
    ).dropna(subset=["destination_station_name"]).filter(
        col("destination_station_name") != ""
    )
    name_window = Window.partitionBy("destination_station_id").orderBy(
        col("snapshot_timestamp").desc_nulls_last(),
        col("destination_station_name").asc(),
    )
    station_names = (
        station_names
        .withColumn("name_rank", row_number().over(name_window))
        .filter(col("name_rank") == 1)
        .drop("name_rank", "snapshot_timestamp")
    )

    rank_window = Window.partitionBy("origin_station_id").orderBy(
        col("trip_count").desc(),
        col("destination_station_id").asc(),
    )
    top_destinations = (
        destination_counts
        .join(station_names, on="destination_station_id", how="inner")
        .withColumn("rank", row_number().over(rank_window))
        .filter(col("rank") <= limit)
        .select(
            "origin_station_id",
            "rank",
            "destination_station_id",
            "destination_station_name",
            "trip_count",
        )
    )

    return processed_stations, top_destinations
