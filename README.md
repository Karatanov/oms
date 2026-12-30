# OMS — development and operations

OMS provides authentication/RBAC, Dashboard, Subprojects, Map, inspections/SIR and original PDF reports, Financial Monitoring, Procurement, Documents and Administration. The default `OMS_BRAND=ur3` profile serves Ukraine Recovery III at [ua-oms.com](https://ua-oms.com/). The separate organizational profile is documented in [isolated deployment](documentation/usif-deployment.md); it must not share the UR III database or credentials. Guest entry opens Dashboard and permits Map navigation, not the authenticated registries.

## Technology and modules

- `composeApp/` — Compose Multiplatform Web UI. Production uses Kotlin/JS (`composeApp.js`) with the Skiko WASM renderer; the separate Kotlin/Wasm target remains available for development/testing.
- `server/` — Ktor/JVM API and packaged Web assets; Exposed repositories, Flyway migrations and filesystem upload storage.
- `shared/` — small Kotlin Multiplatform shared module used by JVM, JS and Wasm targets.
- `server/src/main/resources/db/` — profile/dialect-specific Flyway histories plus shared schema migrations; never edit an applied migration or switch an existing database to another profile's history.
- `documentation/` — the authoritative documentation index, manuals, specifications and D9-D12 reports.

There is no Android/iOS application module in this Phase 1 repository. Mobile packaging, signing and distribution are Phase 2 work; shared KMP extension points remain available.

## Prerequisites

- Git;
- JDK 21 (the Gradle build enforces Java 21 bytecode);
- Docker Engine with Docker Compose for the integrated local stack;
- a current Chromium/Firefox/Safari browser with JavaScript and WebAssembly support. The production JS frontend must not be confused with the optional WasmGC target; no minimum Safari version is asserted here.

Use the checked-in Gradle Wrapper. No global Gradle installation is required.

## Quick start with Docker

1. Copy `.env.example` to an untracked `.env`.
2. Replace `MYSQL_ROOT_PASSWORD`, `DATABASE_PASSWORD` and `OMS_JWT_SECRET` with local development values. Never commit `.env`.
3. Build the complete UI/API image and start the stack:

   ```shell
   docker compose up -d --build
   ```

4. Wait until `docker compose ps` reports both services healthy.
5. Verify **GET** `/health` and **GET** `/api/v1/health` on `http://localhost:${OMS_PORT:-8080}` and open the same base URL in a browser.

In the root local Compose stack, MySQL and uploaded files persist in the `mysql-data` and `oms-uploads` named volumes. Flyway initializes the selected profile's history automatically. UR III uses filesystem-backed uploads; the isolated profile also uses durable database-backed storage. Back up all storage used by the selected profile; MinIO/S3 is not required.

## Development processes

For a backend process outside Docker, export the variables from `.env.example`, start only MySQL with `docker compose up -d mysql`, then run:

```shell
./gradlew :server:run
```

On Windows use `./gradlew.bat`. The Web development server commands are:

```shell
./gradlew :composeApp:wasmJsBrowserDevelopmentRun
./gradlew :composeApp:jsBrowserDevelopmentRun
```

The development UI calls `http://localhost:8080/api/v1`. The integrated production image serves UI and API from one origin.

## Configuration

`.env.example` is the source of truth for local environment names. Required persistent-deployment values are database credentials and a random `OMS_JWT_SECRET` of at least 32 characters. `OMS_UPLOAD_DIR` selects the filesystem root; `OMS_LOG_LEVEL` defaults to `INFO`; `CORS_ALLOWED_HOST` is needed only when the frontend is hosted on a different origin.

For the UR III profile, procurement refresh defaults to five minutes after startup and every 24 hours; subproject refresh defaults to ten minutes and every 24 hours. Payment monitoring auto-refresh is opt-in (`PAYMENT_MONITORING_AUTO_REFRESH_ENABLED=true`). These schedules do not run for the isolated profile. Configure the server environment, not just an unused `.env` entry: Compose only passes variables declared in its `environment`/`env_file`. Approved-source access and manual upload are described in [Google Drive imports](documentation/google-drive-procurement.md). Failed validation preserves the preceding registry. Registry replacement is a data-changing operation, not a diagnostic test.

No production credentials, TLS keys or production `.env` file belong in Git.

## Build and test

Representative handover commands (Windows: use `gradlew.bat`) are:

```shell
./gradlew :shared:allTests
./gradlew -PrenderJsOnly :composeApp:jsBrowserTest
./gradlew -PrenderJsOnly :composeApp:jsBrowserProductionWebpack
./gradlew :server:test
./gradlew :server:installDist
docker compose build
```

`server:test` contains API/security and SIR workflow coverage. The shared and Web suites are environment-independent. Docker is required for the production-like MySQL/Flyway/startup rehearsal. Browser acceptance checks use the packaged application and the workflows described in the User Manual and D9 report.

## Database, storage and operations

Flyway applies pending migrations at startup. UR III uses `db/migration` (or generated `db/migration-tidb` for TiDB), while the isolated profile starts from schema-only `db/isolated`; both include `db/common`. Do not treat the seed counts in historical migration notes as current registry totals. Older UR III migrations contain deliberate data replacement: review every pending migration and back up the database and uploads before an upgrade. See [database operations](documentation/DATABASE.md).

Health endpoints are unauthenticated. Business endpoints use `/api/v1`; browser authentication supports the HTTP-only session cookie and a tab-scoped Bearer JWT for cookie-restricted/cross-origin sessions. Backend authorization is authoritative. [API conventions](documentation/API.md) describe errors and restoration.

For deployment, smoke testing, rollback and recovery use the D11 report and Administrator Guide linked from [the documentation index](documentation/README.md).

### Production deployment via GHCR

Every push to `master` runs [Publish OMS container](.github/workflows/publish-ghcr.yml). It builds the production `linux/amd64` image on GitHub Actions, publishes `ghcr.io/karatanov/oms:latest` and an immutable SHA tag, and uses the GitHub Actions cache for Docker/Gradle layers.

The production host is `https://ua-oms.com/`. Its deployment process consumes the published GHCR image; Render is retired and must not be used for OMS deployments.

### Frontend on GitHub Pages

[Publish OMS frontend to GitHub Pages](.github/workflows/publish-pages.yml) remains available as a legacy preview at `https://karatanov.github.io/oms/`; it calls the public API at `https://ua-oms.com/api/v1`. Production is `https://ua-oms.com/`.

GitHub Pages publishes the preview automatically. Production deployment, including frontend and backend changes, is handled only by the new ua-oms.com hosting workflow.

Successful compilation or push does not prove deployment. Use `node tools/check-release-status.mjs` to compare the exact commit's workflow results with the public `/version`, `/health` and `/ready` endpoints. See [release verification](documentation/RELEASE_STATUS.md) and [the December site/documentation review](documentation/SITE_REVIEW_2026_12.md).

## Documentation

Start with [documentation/README.md](documentation/README.md). It identifies the authoritative architecture, database/ERD, API, UAT, manuals, deployment and handover artifacts.
