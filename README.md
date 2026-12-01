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

## How detection works

Each upload becomes one row in `runs` and one row per test case in `test_results`
(see `src/main/resources/db/migration`). A test is flaky when, for the same repo and commit, at least
one run passed it and another failed or errored it. Skipped results are ignored. Uploading the same
`runId` twice for a repo stores it once, so CI can retry an upload safely.

`FlakyDetectionTest` covers this end to end against a real Postgres started by Testcontainers, so
Docker must be running for `mvn verify`.

## Status

Phase 1 (core ingest and detection) is done: uploads are parsed, stored in Postgres, and tests that
passed and failed on the same commit show up at `/api/flaky-tests`. Phase 2, the rerun lab, is next.
