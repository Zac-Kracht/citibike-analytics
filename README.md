# CitiBike Analytics

An end-to-end, full stack application for exploring New York City Citi Bike stations and travel patterns. The platform ingests live GBFS feeds and monthly trip history, transforms them into analytics, serves station data through a Java API, and displays the results in an interactive map.

> **Project status:** Active development. The project is not yet deployed as a public production demo. Live links and screenshots can be added here when available.

## What it does

- Displays Citi Bike stations on an interactive New York City map, including live station availability and capacity information.
- Lets a user select a station to see its top five destinations, calculated from recent trip history.
- Focuses the map on the selected station and its destinations; destination tiles can be hovered to preview a station and selected to explore it.
- Ingests station information, station status, and monthly NYC and Jersey City trip history.
- Keeps raw source data and processed datasets in an S3 data lake, while DynamoDB serves low-latency station and destination lookups.
- Provides a dev environment and a production-oriented configuration through AWS CDK.

## Architecture

```mermaid
flowchart LR
    subgraph Sources[External data sources]
        GBFS[NYC Citi Bike GBFS API<br/>Station info and status]
        Trips[Citi Bike monthly trip history<br/>NYC and Jersey City archives]
    end

    subgraph Ingestion[AWS ingestion]
        Schedules[EventBridge schedules]
        Ingest[Python AWS Lambda<br/>GBFS polling and trip downloads]
        Bronze[(Amazon S3<br/>Bronze raw data)]
        Live[(DynamoDB<br/>Live station status)]
    end

    subgraph Processing[AWS Glue processing]
        GbfsJob[GBFS Bronze to Silver<br/>Hourly Glue job]
        TripsEvent[EventBridge object-created event<br/>Monthly success marker]
        Workflow[Trips Glue Workflow]
        TripsJob[Trips Bronze to Silver]
        GoldJob[Trips Silver to Gold]
        Silver[(Amazon S3<br/>Silver Parquet data)]
        Gold[(Amazon S3<br/>Gold destination snapshots)]
        Destinations[(DynamoDB<br/>Current snapshot pointer<br/>and ranked destinations)]
    end

    subgraph Serving[API and web application]
        Gateway[API Gateway HTTP API]
        Api[Java 21 Spring Boot<br/>Lambda with SnapStart]
        Web[React and TypeScript<br/>MapLibre interactive map]
    end

    GBFS --> Ingest
    Trips --> Ingest
    Schedules --> Ingest
    Ingest --> Bronze
    Ingest --> Live
    Bronze --> GbfsJob
    GbfsJob --> Silver
    Bronze --> TripsEvent
    TripsEvent --> Workflow
    Workflow --> TripsJob
    TripsJob --> Silver
    TripsJob --> GoldJob
    Silver --> GoldJob
    GoldJob --> Gold
    GoldJob --> Destinations
    Live --> Api
    Destinations --> Api
    Web --> Gateway
    Gateway --> Api
    Api --> Gateway
    Gateway --> Web
```

### Data flow

1. Scheduled ingestion polls GBFS station status and station information. It writes raw JSON to S3 Bronze and updates the live station table in DynamoDB.
2. Monthly ingestion downloads NYC and Jersey City trip archives, writes the CSV files to Bronze, and emits a `_SUCCESS` marker after both sources complete.
3. Glue transforms GBFS JSON and trip CSVs into partitioned Parquet datasets in S3 Silver. The marker starts a Glue workflow that runs trips Bronze-to-Silver and then Silver-to-Gold on success.
4. The Gold job uses the latest processed trip month and the two prior complete months to rank up to five destinations per station. It stores a historical snapshot in S3 and writes snapshot metadata and ranked destinations to DynamoDB for API reads.
5. The Spring Boot API reads station and destination data from DynamoDB. It caches the full station list in memory and periodically refreshes it; destination data is retrieved for the selected station.
6. The React application calls the API and renders station availability and destination exploration on the map.

### API surface

| Method and path | Purpose |
| --- | --- |
| `GET /api/v1/stations` | Return station details and current availability for the map |
| `GET /api/v1/stations/{stationId}/top-destinations?limit=5` | Return the station's current destination snapshot and up to five ranked destinations; `limit` can be from 1 to 5 |

## Technology

| Area | Technologies |
| --- | --- |
| Web application | React, TypeScript, Vite, MapLibre GL, React Map GL, deck.gl, Tailwind CSS |
| API | Java 21, Spring Boot, AWS SDK for Java, API Gateway HTTP API, AWS Lambda SnapStart |
| Ingestion | Python 3.11, AWS Lambda, EventBridge, Citi Bike GBFS API, monthly trip archive downloads |
| Data engineering | Python, PySpark, AWS Glue, Glue Workflows, Parquet |
| Data storage | Amazon S3 data lake, DynamoDB |
| Infrastructure and delivery | AWS CDK v2 (Python), GitHub Actions, GitHub OIDC deployment role |
| Testing | Vitest and React Testing Library; JUnit; pytest; PySpark and Chispa; CDK assertions |

## Engineering highlights

- Uses an on-demand API Lambda with SnapStart instead of keeping an API container service running continuously, matching the traffic profile of a portfolio application.
- Separates frequently refreshed live station status from derived trip analytics, with data modeled around each read pattern.
- Stores immutable, timestamped Gold snapshots in S3 and uses per-station `SNAPSHOT#CURRENT` metadata in DynamoDB to point API reads at the latest published snapshot.
- Connects monthly processing through an event-driven Glue workflow, so Silver-to-Gold runs only after Bronze-to-Silver succeeds. No-op monthly ingestion does not publish an unnecessary snapshot.
- Uses an in-memory API cache for the full station list to reduce repeated DynamoDB scans while keeping refresh frequency configurable.
- Defines environment-specific infrastructure and access through CDK, including a private S3 data lake, scoped IAM grants, encrypted DynamoDB tables, and a production WAF configuration with origin-header verification, AWS managed rules, and rate limiting.

## Repository map

| Directory | Purpose |
| --- | --- |
| [`citibike-web/`](citibike-web/) | Interactive React map and destination panel |
| [`api/`](api/) | Spring Boot REST API and Lambda handler |
| [`lambda/`](lambda/) | GBFS and monthly trip ingestion function |
| [`etl/`](etl/) | Glue job entry points and reusable PySpark transformations |
| [`infra/`](infra/) | AWS CDK stacks and environment configuration |

Each directory has its own README with local setup, tests, and build or deployment instructions:

- [Web application](citibike-web/README.md)
- [API](api/README.md)
- [Ingestion Lambda](lambda/README.md)
- [ETL](etl/README.md)
- [AWS infrastructure](infra/README.md)

## Development and local use

The web application can run against either the dev API or its Mock Service Worker fixtures. The API, ingestion Lambda, ETL transformations, and CDK infrastructure each have their own local test and development setup. Start with the README for the component you want to work on; the [web app README](citibike-web/README.md) is the quickest way to explore the map locally.

The main CI workflow runs API, Lambda, and ETL checks on relevant changes. On successful pushes to `main`, it builds the shaded API JAR and deploys the dev infrastructure using GitHub Actions OIDC. Frontend checks are configured separately in the web project workflow.
