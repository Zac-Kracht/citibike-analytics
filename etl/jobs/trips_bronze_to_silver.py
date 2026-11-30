import sys

import boto3
from awsglue.utils import getResolvedOptions
from awsglue.context import GlueContext
from awsglue.job import Job
from pyspark.context import SparkContext

from citibike_etl.transformations.trips import transform_trips_bronze_to_silver
from citibike_etl.utils.logging import get_logger

logger = get_logger("trips_bronze_to_silver_etl")

args = getResolvedOptions(
    sys.argv, 
    ["JOB_NAME", "DATA_LAKE_BUCKET", "ENV_NAME"]
)

sc = SparkContext()
glueContext = GlueContext(sc)
spark = glueContext.spark_session
job = Job(glueContext)
job.init(args["JOB_NAME"], args)

spark.conf.set("spark.sql.parquet.fs.optimized.committer.optimization-enabled", "true")
spark.conf.set("spark.sql.sources.partitionOverwriteMode", "dynamic")

DATA_LAKE_BUCKET = args["DATA_LAKE_BUCKET"]
SILVER_TRIPS_S3_PATH = f"s3://{DATA_LAKE_BUCKET}/silver/trips/"
GLUE_BOOKMARK_CTX = "trips_bronze_to_silver_ctx"


def _set_workflow_run_properties(properties: dict[str, str]) -> None:
    """Share processing details with later jobs in the current Glue workflow."""
    workflow_args = {"--WORKFLOW_NAME", "--WORKFLOW_RUN_ID"}
    if not workflow_args.issubset(sys.argv):
        return

    args = getResolvedOptions(sys.argv, ["WORKFLOW_NAME", "WORKFLOW_RUN_ID"])
    glue_client = boto3.client("glue")
    current_properties = glue_client.get_workflow_run_properties(
        Name=args["WORKFLOW_NAME"],
        RunId=args["WORKFLOW_RUN_ID"],
    )["RunProperties"]
    current_properties.update(properties)
    glue_client.put_workflow_run_properties(
        Name=args["WORKFLOW_NAME"],
        RunId=args["WORKFLOW_RUN_ID"],
        RunProperties=current_properties,
    )


def _get_optional_arg(arg_name: str, default_value=None):
    """Retrieves an optional Glue argument if passed in sys.argv, otherwise returns default_value."""
    if f"--{arg_name}" in sys.argv:
        return getResolvedOptions(sys.argv, [arg_name])[arg_name]
    return default_value

def _get_data_source():
    """Get source data as a DynamicFrame. Use optional arg RERUN_PATH to ingest specific partition, else all new files will be processed."""
    bronze_s3_path = _get_optional_arg("RERUN_PATH", f"s3://{DATA_LAKE_BUCKET}/bronze/trips/") # ex. bronze/trips/year=2026/month=08/

    return glueContext.create_dynamic_frame.from_options(
        connection_type="s3",
        connection_options={
            "paths": [bronze_s3_path],
            "recurse": True
        },
        format="csv",
        format_options={"withHeader": True},
        transformation_ctx=GLUE_BOOKMARK_CTX
    )

def process_monthly_trips() -> None:
    bronze_trips_df = _get_data_source().toDF()

    if bronze_trips_df.rdd.isEmpty():
        logger.info("No new bronze trips files to process; completing as a no-op.")
        _set_workflow_run_properties({"trips_processed": "false"})
        return

    silver_trips_df = transform_trips_bronze_to_silver(bronze_trips_df)

    silver_trips_df.cache()
    count = silver_trips_df.count()
    if count == 0:
        logger.info("No valid trips rows to write; completing as a no-op.")
        silver_trips_df.unpersist()
        _set_workflow_run_properties({"trips_processed": "false"})
        return

    latest_month = max(
        (int(row.year), int(row.month))
        for row in silver_trips_df.select("year", "month").distinct().collect()
    )
    logger.info(f"Writing {count} rows for trips to {SILVER_TRIPS_S3_PATH}")
    silver_trips_df.show(n=10, truncate=False)
    logger.info(f"Writing silver parquet to: {SILVER_TRIPS_S3_PATH}")

    silver_trips_df.write.mode("append").partitionBy("year", "month").parquet(SILVER_TRIPS_S3_PATH)
    logger.info("Successfully wrote trips data to S3.")
    _set_workflow_run_properties({
        "trips_processed": "true",
        "trips_latest_year": str(latest_month[0]),
        "trips_latest_month": str(latest_month[1]),
    })
    silver_trips_df.unpersist()


def main():
    try:
        process_monthly_trips()
    except Exception as e:
        logger.error(f"Error encountered during ETL: {str(e)}", exc_info=True)
        raise e

    job.commit()
    logger.info("Trips Bronze to Silver Glue job completed successfully.")

if __name__ == "__main__":
    main()
