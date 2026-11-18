# flakelab
Finds flaky tests in your JVM CI runs and diagnoses why they fail: timing, test order, or concurrency.

## Running it locally

You need Java 21, Maven and Docker.

```sh
docker compose up -d        # Postgres on localhost:5432, user/password flakelab
mvn spring-boot:run
```

`mvn verify` runs the tests and checks formatting (google-java-format via Spotless).
Run `mvn spotless:apply` to fix formatting.

## Uploading results from CI

Post every JUnit XML file from one CI run in a single request:

```sh
curl -F repo=acme/payments -F commit=$GIT_SHA -F runId=$CI_JOB_ID \
     $(for f in target/surefire-reports/TEST-*.xml; do echo -F reports=@$f; done) \
     http://localhost:8080/api/runs
```

Tests that both passed and failed on the same commit are listed at
`GET /api/flaky-tests?repo=acme/payments`.

## Status

Phase 1 (core ingest) is in progress. Report parsing and the upload endpoint work; storing runs and
the flaky test query are waiting on the first Flyway migration in `src/main/resources/db/migration`.
