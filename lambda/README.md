# CitiBike ingestion Lambda

This Python Lambda polls the Citi Bike GBFS API and downloads monthly trip history. It writes raw source data to the data lake's bronze S3 prefix and updates the live station status table in DynamoDB.

## Event contract

The handler is `src.handler.lambda_handler`. Invoke it with one of these event bodies:

| `poll_type` | Work | CDK trigger |
| --- | --- | --- |
| `status` | Fetch GBFS station status, update live station records, and write the response to `bronze/gbfs/station_status/` | Scheduled every 30 minutes in dev and every 3 minutes in prod |
| `info` | Fetch GBFS station information, update live station records, and write the response to `bronze/gbfs/station_info/` | Daily at 12:00 UTC |
| `trips` | Download NYC and Jersey City monthly trip CSV archives, write extracted CSV files to `bronze/trips/year=YYYY/month=M/`, and create `_SUCCESS` when both cities complete | Scheduled monthly on the 15th at 06:00 UTC |

For example, a Lambda test event for station status is:

```json
{"poll_type":"status"}
```

The trips handler normally chooses the previous UTC calendar month. For a historical rerun, provide `rerun_month` in `YYYYMM` format:

```json
{"poll_type":"trips","rerun_month":"202608"}
```

The success marker is consumed by the EventBridge rule that starts the trips Glue workflow. A workflow rerun for an old month should therefore use the matching `rerun_month` value when invoking ingestion.

## Configuration

CDK supplies these required environment variables:

- `DATA_LAKE_BUCKET_NAME`: S3 data lake bucket
- `DYNAMODB_TABLE_NAME`: live station status DynamoDB table
- `GBFS_DISCOVERY_URL`: GBFS discovery document URL

Optional values are `ENV_NAME`, `OWNER_CONTACT`, and `LANGUAGE_CODE`. AWS credentials are supplied by the Lambda execution role in AWS. The role needs permission to write to the data lake bucket and update the live station table.

## Run tests and lint

From this directory, install the Python dependencies and run tests:

```bash
python3 -m venv .venv
source .venv/bin/activate
python -m pip install -r requirements.txt
pytest
```

Run Ruff checks with:

```bash
ruff check .
```

The tests mock AWS and HTTP interactions; they do not invoke the deployed Lambda.

## Deployment

The Lambda is defined in `infra/infra/data_pipeline_stack.py`. CDK packages the `lambda/` directory as the function asset, excluding local virtual environments, caches, Git metadata, bytecode, and `node_modules`. Deploy it through the infrastructure project; see [the infra README](../infra/README.md) for setup and deployment commands.
