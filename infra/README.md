# AWS infrastructure

This directory contains the AWS CDK v2 Python app for the CitiBike project. It provisions the data lake and ingestion pipeline, network, and API resources. The app defaults to the `dev` environment; choose `dev` or `prod` using the CDK context value `env`.

## Stacks

- **DataPipeline**: private S3 data lake, live station and top-destinations DynamoDB tables, ingestion Lambda and schedules, Glue jobs, and the event-driven trips Glue workflow.
- **Network**: VPC with public and isolated subnets and AWS service endpoints.
- **API**: API Gateway HTTP API integrated with a Java 21 Lambda alias using SnapStart, plus optional WAF resources based on environment configuration.
- **GitHub OIDC setup**: identity provider and role used by the GitHub Actions deployment workflow.

Environment values such as resource retention, polling intervals, logging retention, and WAF enablement are defined in `infra/config.py`. The `dev` configuration uses destroy removal policies and is intended for development. Review configuration and the synthesized template before deploying to an account with persistent resources.

## Requirements

- Python 3.10 or later
- Node.js and npm
- JDK 21 and Maven Wrapper (needed to build the API Lambda JAR before CDK synthesis/deploy)
- AWS CLI credentials for the target AWS account and region

The CDK CLI gets account and region from `CDK_DEFAULT_ACCOUNT` and `CDK_DEFAULT_REGION`, which are normally populated when deploying with the AWS CLI profile. Make sure the selected credentials point to the intended account before deploying.

## Install dependencies

From this directory:

```bash
python3 -m venv .venv
source .venv/bin/activate
python -m pip install -r requirements.txt
npm ci
```

For infrastructure unit tests, install the development requirements too:

```bash
python -m pip install -r requirements-dev.txt
```

If this is the first deployment to an account and region, bootstrap CDK once:

```bash
npx cdk bootstrap aws://ACCOUNT_ID/REGION
```

Replace the placeholders with the target AWS account ID and region.

## Build the API artifact

The API stack references a specific shaded JAR path, so build it before running CDK synth or deploy. From the repository root:

```bash
cd api
./mvnw clean package -DskipTests
cd ../infra
```

This must produce `api/target/api-0.0.1-SNAPSHOT.jar`. See the [API README](../api/README.md) for details on the Lambda package and tests.

## Inspect and deploy

List stacks for an environment:

```bash
npx cdk ls -c env=dev
```

Synthesize and inspect the CloudFormation templates:

```bash
npx cdk synth -c env=dev --all
npx cdk diff -c env=dev --all
```

Deploy all stacks to the selected account:

```bash
npx cdk deploy -c env=dev --all
```

Use `-c env=prod` to target the production configuration. Review `cdk diff` and confirm the AWS credentials and environment before deployment. CDK outputs include the API endpoint URL.

The GitHub Actions workflow builds the API JAR and deploys the dev stacks after its checks pass. Keep local setup and build steps aligned with `.github/workflows/backend.yml` when changing the deployment pipeline.

## Run infrastructure unit tests

From this directory, with the development requirements installed:

```bash
source .venv/bin/activate
pytest
```

The tests synthesize CDK constructs and inspect the resulting infrastructure; they do not deploy resources to AWS.
