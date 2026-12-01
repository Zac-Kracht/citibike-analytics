import sys
from datetime import datetime, timezone

import boto3
from awsglue.context import GlueContext
from awsglue.job import Job
from awsglue.utils import getResolvedOptions
from pyspark.context import SparkContext
from pyspark.sql.functions import lit

from citibike_etl.transformations.top_destinations import (
    build_station_mapping,
    calculate_top_destinations,
    filter_trips_to_months,
    get_last_three_complete_months,
    get_month_window,
    get_three_months_ending_at,
)
from citibike_etl.utils.logging import get_logger

logger = get_logger("trips_silver_to_gold_etl")

args = getResolvedOptions(
    sys.argv,
    ["JOB_NAME", "DATA_LAKE_BUCKET", "ENV_NAME", "TOP_DESTINATIONS_TABLE_NAME"],
)

sc = SparkContext()
glue_context = GlueContext(sc)
spark = glue_context.spark_session
job = Job(glue_context)
job.init(args["JOB_NAME"], args)

spark.conf.set("spark.sql.parquet.fs.optimized.committer.optimization-enabled", "true")
spark.conf.set("spark.sql.sources.partitionOverwriteMode", "dynamic")

DATA_LAKE_BUCKET = args["DATA_LAKE_BUCKET"]
TOP_DESTINATIONS_TABLE_NAME = args["TOP_DESTINATIONS_TABLE_NAME"]
SILVER_TRIPS_S3_PATH = f"s3://{DATA_LAKE_BUCKET}/silver/trips/"
SILVER_STATION_INFO_S3_PATH = f"s3://{DATA_LAKE_BUCKET}/silver/station_info/"
GOLD_TOP_DESTINATIONS_S3_PATH = f"s3://{DATA_LAKE_BUCKET}/gold/top_destinations/"
TOP_DESTINATIONS_LIMIT = 5


def _get_months_for_run(now: datetime) -> list[tuple[int, int]] | None:
    """Use the month's Bronze actually processed, or current-month fallback.

    A workflow no-op should not publish a new snapshot. A workflow run that
    processed data must have published its month from the Bronze job; fail
    rather than silently generating a snapshot for the wrong period.
    """
    workflow_args = {"--WORKFLOW_NAME", "--WORKFLOW_RUN_ID"}
    if not workflow_args.issubset(sys.argv):
        return get_last_three_complete_months(now.date())

    args = getResolvedOptions(sys.argv, ["WORKFLOW_NAME", "WORKFLOW_RUN_ID"])
    workflow_properties = boto3.client("glue").get_workflow_run_properties(
        Name=args["WORKFLOW_NAME"],
        RunId=args["WORKFLOW_RUN_ID"],
    )["RunProperties"]

    if workflow_properties.get("trips_processed") == "false":
        logger.info("Bronze to Silver processed no new trips; skipping Gold snapshot.")
        return None

    try:
        latest_year = int(workflow_properties["trips_latest_year"])
        latest_month = int(workflow_properties["trips_latest_month"])
    except (KeyError, ValueError) as error:
        raise RuntimeError(
            "Trips workflow did not provide the month processed by Bronze to Silver."
        ) from error

    return get_three_months_ending_at(latest_year, latest_month)


def _write_gold_snapshot(snapshot_df) -> None:
    logger.info("Writing Gold top-destinations snapshot to %s", GOLD_TOP_DESTINATIONS_S3_PATH)
    (
        snapshot_df.write
        .mode("append")
        .partitionBy("snapshot_id")
        .parquet(GOLD_TOP_DESTINATIONS_S3_PATH)
    )


def _write_dynamodb_snapshot(snapshot_rows, snapshot_metadata: dict) -> None:
    table = boto3.resource("dynamodb").Table(TOP_DESTINATIONS_TABLE_NAME)

    # Write every immutable snapshot item before moving any station's current pointer.
    with table.batch_writer() as batch:
        for row in snapshot_rows:
            if row.rank is None:
                continue
            rank = int(row.rank)
            batch.put_item(Item={
                "PK": f"STATION#{row.origin_station_id}#SNAPSHOT#{snapshot_metadata['snapshot_id']}",
                "SK": f"DESTINATION#{rank:02d}",
                "rank": rank,
                "destination_station_id": row.destination_station_id,
                "destination_station_name": row.destination_station_name,
                "trip_count": int(row.trip_count),
            })

    # Publish pointers only after all destination writes have completed successfully.
    with table.batch_writer() as batch:
        for station_id in snapshot_metadata["processed_station_ids"]:
            batch.put_item(Item={
                "PK": f"STATION#{station_id}",
                "SK": "SNAPSHOT#CURRENT",
                "snapshot_id": snapshot_metadata["snapshot_id"],
                "window_start": snapshot_metadata["window_start"],
                "window_end": snapshot_metadata["window_end"],
                "generated_at": snapshot_metadata["generated_at"],
            })


def process_top_destinations() -> None:
    now = datetime.now(timezone.utc)
    snapshot_id = now.strftime("%Y%m%dT%H%M%S%fZ")
    generated_at = now.isoformat(timespec="microseconds").replace("+00:00", "Z")
    months = _get_months_for_run(now)
    if months is None:
        return
    window_start, window_end = get_month_window(months)

    logger.info("Processing trip partitions for months: %s", months)
    trips_df = filter_trips_to_months(
        spark.read.parquet(SILVER_TRIPS_S3_PATH),
        months,
    )
    station_info_df = spark.read.parquet(SILVER_STATION_INFO_S3_PATH)

    station_mapping_df = build_station_mapping(station_info_df).cache()
    processed_stations_df, destinations_df = calculate_top_destinations(
        trips_df,
        station_mapping_df,
        TOP_DESTINATIONS_LIMIT,
    )

    processed_station_ids = [
        row.origin_station_id
        for row in processed_stations_df.select("origin_station_id").collect()
    ]
    if not processed_station_ids:
        logger.warning("No mapped trip origins found for the three-month window; no snapshot published")
        station_mapping_df.unpersist()
        return

    snapshot_df = (
        processed_stations_df
        .join(destinations_df, on="origin_station_id", how="left")
        .withColumn("snapshot_id", lit(snapshot_id))
        .withColumn("window_start", lit(window_start.isoformat()))
        .withColumn("window_end", lit(window_end.isoformat()))
        .withColumn("generated_at", lit(generated_at))
        .select(
            "snapshot_id",
            "window_start",
            "window_end",
            "generated_at",
            "origin_station_id",
            "rank",
            "destination_station_id",
            "destination_station_name",
            "trip_count",
        )
        .cache()
    )

    logger.info(
        "Publishing snapshot %s for %s processed stations",
        snapshot_id,
        len(processed_station_ids),
    )
    _write_gold_snapshot(snapshot_df)

    rows = snapshot_df.collect()
    snapshot_metadata = {
        "snapshot_id": snapshot_id,
        "window_start": window_start.isoformat(),
        "window_end": window_end.isoformat(),
        "generated_at": generated_at,
        "processed_station_ids": processed_station_ids,
    }
    _write_dynamodb_snapshot(rows, snapshot_metadata)

    snapshot_df.unpersist()
    station_mapping_df.unpersist()
    logger.info("Successfully published top-destinations snapshot %s", snapshot_id)


def main() -> None:
    process_top_destinations()
    job.commit()
    logger.info("Trips Silver to Gold Glue job completed successfully")


if __name__ == "__main__":
    main()
