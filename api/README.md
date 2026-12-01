# CitiBike Analytics API

Spring Boot REST API for station status and station destination analytics. The API runs locally as a Spring Boot application and is packaged as a shaded JAR for AWS Lambda.

## Requirements

- JDK 21
- Maven (optional; the repository includes the Maven Wrapper)
- Docker, if running the integration tests that use Testcontainers
- Access to the configured DynamoDB tables when exercising API routes locally

Check the installed Java version:

```bash
java -version
```

## Run locally

From the repository root:

```bash
cd api
./mvnw spring-boot:run
```

The default `local` profile starts the API on `http://localhost:8080` and configures DynamoDB at `http://localhost:8000`, using the local table names in `src/main/resources/application-local.properties`. Start a local DynamoDB instance and create/populate those tables before calling routes that read station data. You can select another profile with `SPRING_PROFILES_ACTIVE`, for example:

```bash
SPRING_PROFILES_ACTIVE=dev ./mvnw spring-boot:run
```

The `dev` and `prod` profiles expect the DynamoDB table names to be supplied through `DYNAMODB_STATIONS_TABLE_NAME` and `DYNAMODB_TOP_DESTINATIONS_TABLE_NAME`. The AWS SDK also needs credentials and a region for local access to AWS resources.

## Run tests

Run unit tests:

```bash
./mvnw test
```

Run the full verification lifecycle, including integration tests and the configured Checkstyle check:

```bash
./mvnw verify
```

Integration tests use Testcontainers; Docker must be available to the test process.

## Build the AWS Lambda artifact

Build the deployment JAR from the `api` directory:

```bash
./mvnw clean package -DskipTests
```

This project uses the Maven Shade Plugin at the `package` phase to put the application and its dependencies into one JAR. The Spring Boot Maven plugin is skipped for packaging, so use `package` and the shaded output; do not use `spring-boot:repackage` as the Lambda artifact build step.

The resulting artifact must be:

```text
api/target/api-0.0.1-SNAPSHOT.jar
```

The Lambda handler configured in the CDK stack is:

```text
com.citibike.api.StreamLambdaHandler
```

The CDK API stack loads the JAR from `../api/target/api-0.0.1-SNAPSHOT.jar` relative to the `infra` directory. Build the JAR before running CDK deploy or synth, and keep the artifact path in sync if the Maven artifact name or version changes.

From the repository root, the build and deployment sequence is:

```bash
cd api
./mvnw clean package -DskipTests
cd ../infra
npx cdk deploy
```

`-DskipTests` skips test execution for packaging, but still compiles the test sources. To build and run verification before packaging, use `./mvnw clean verify`; the `verify` lifecycle also produces the shaded JAR.
