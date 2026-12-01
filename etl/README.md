# CitiBike ETL

PySpark transformations and AWS Glue jobs for the CitiBike data lake. The pipeline stores raw feeds in **bronze**, validated and normalized Parquet data in **silver**, and derived analytics in **gold**.

## Data flows

| Job | Input | Output | Trigger |
| --- | --- | --- | --- |
| `jobs/gbfs_bronze_to_silver.py` | `bronze/gbfs/station_status/` and `bronze/gbfs/station_info/` JSON | Partitioned Parquet under `silver/station_status/` and `silver/station_info/` | Hourly Glue schedule; processes both data types by default |
| `jobs/trips_bronze_to_silver.py` | New monthly CSV files under `bronze/trips/` | Partitioned Parquet under `silver/trips/year=YYYY/month=M/` | Event starts the trips Glue workflow when a monthly `_SUCCESS` object arrives |
| `jobs/trips_silver_to_gold.py` | Recent silver trips and silver station information | Snapshot data under `gold/top_destinations/` and ranked snapshot items in DynamoDB | Runs after the trips Bronze-to-Silver job succeeds in the workflow |

The trips Gold job selects the three complete months ending in the latest month processed by the Bronze-to-Silver job. For a manual run outside a workflow, it uses the last three complete calendar months. Historical trip reruns must pass the source month through the workflow properties so Gold generates a snapshot for that historical window.

Top destinations map trip station short names to GBFS station IDs, exclude self-destination trips, rank destinations by trip count, and publish up to five destinations per processed origin station. Each run writes a unique snapshot to S3 and DynamoDB, then updates `SNAPSHOT#CURRENT` metadata for stations included in that run. A station processed with no qualifying destinations receives current snapshot metadata but no ranked destination items.

## Repository layout

- `jobs/`: Glue entry point scripts
- `src/citibike_etl/transformations/`: reusable Spark transformations
- `src/citibike_etl/utils/`: shared utilities such as logging
- `tests/`: transformation unit tests

## Development setup

The project uses Poetry. Install Poetry, then from this directory:

```bash
poetry install
```

The project targets Python 3.10 or later and pins PySpark 3.3.0. PySpark local execution requires Java; the CI workflow uses Java 17.

Run the unit tests:

```bash
poetry run pytest
```

Run lint checks:

```bash
poetry run ruff check .
```

The tests exercise the reusable transformations locally; AWS Glue-specific job entry points (`awsglue` imports) run in AWS Glue rather than a standard local Python environment.

## Glue arguments and data locations

CDK supplies each Glue job with `DATA_LAKE_BUCKET` and `ENV_NAME`; the Silver-to-Gold job also receives `TOP_DESTINATIONS_TABLE_NAME`. Scripts use these prefixes within that bucket:

```text
bronze/gbfs/station_status/
bronze/gbfs/station_info/
bronze/trips/
silver/station_status/
silver/station_info/
silver/trips/
gold/top_destinations/
```

The GBFS job accepts `DATA_TO_PROCESS` (`ALL`, `STATION_STATUS`, or `STATION_INFO`). Both Bronze-to-Silver jobs support rerun path arguments for targeted reprocessing. The trips Bronze job uses Glue bookmarks in its normal workflow runs; the Silver-to-Gold job reads the needed silver partitions and does not use bookmarks.

## Deployment

Glue jobs, their scripts and the trips workflow are created by CDK in `infra/infra/data_pipeline_stack.py`. CDK uploads job scripts and the shared `src/` package as assets. See [the infra README](../infra/README.md) for dependency setup, synthesis, and deployment instructions.
