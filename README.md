# flakelab
Finds flaky tests in your JVM CI runs and diagnoses why they fail: timing, test order, or concurrency.

## Running it locally

You need Java 21, Maven and Docker.

```sh
docker compose up -d        # Postgres on localhost:5432 (user/password flakelab), Kafka on localhost:9092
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

## How the rerun lab works

A flaky test is a *suspect*. The rerun lab checks out the suspect's commit into a temp folder and
runs experiments on it with Maven, recording every attempt in Postgres:

1. **Isolation.** The test alone, 20 times, each in a new JVM. Failing here means the cause is inside
   the test (sleeps, timeouts, the clock), so the verdict is **timing** and the lab stops.
2. **Shuffled order.** The test's whole class, 20 times, each in a random order with a recorded
   seed. Failing in some orders but not others means **order-dependent**.
3. **Polluter search.** For an order-dependent test, the tests that ran before it in every failing
   order are bisected, replaying chosen orders, until one test is left: the **polluter**.
4. **Parallel.** If it passed alone and in every order, the whole class runs 20 times with all its
   tests at once on 8 threads (JUnit's parallel execution). Failing only here means **concurrency**:
   it shares something with another test that isn't thread-safe.

A test that never fails within the budget is **not reproduced**, and one that fails in a pattern no
rule explains is **inconclusive**. The latest verdict for a test is at
`GET /api/verdicts/latest?repo=…&className=…&testName=…`.

Budgets and timeouts are settings under `flakelab.lab` in `application.yml`: `isolation-runs`,
`shuffled-runs`, `polluter-search-runs`, `parallel-runs`, `parallel-threads`, `experiment-time-limit`
and `test-timeout`.

`RerunLabEndToEndTest` runs all of it against `samples/checkout-service`, a small project with two
planted bugs. In one, a test changes the JVM's default locale and never restores it; the test checks
that the verdict names `formatsForGermanCustomers` as the polluter. In the other, the current tenant
is kept in a static field instead of a `ThreadLocal`, so invoice tests running at the same time
overwrite each other's tenant; the test checks that the verdict is concurrency. Each case uploads a
passing and a failing CI run, finds the flaky test and investigates it. The rerun tests run Maven themselves, so `mvn verify`
needs `mvn` on the path (the CI image has it) and takes a few minutes.

## How work flows through Kafka

An upload only writes to Postgres and returns. Everything after that is asynchronous:

1. **Relay.** `runs` doubles as an outbox: a new run has `published_at` null until a background
   relay publishes a `RunReceived` event for it to `flakelab.runs`, keyed by repo. If Kafka is down,
   uploads still succeed and the relay catches up later.
2. **Analyzer.** Consumes run events, records every test that is now flaky on the run's commit in
   `suspects` (once per test per commit), and publishes a `SuspectFound` event for each new one to
   `flakelab.suspects`, keyed by the test.
3. **Rerun workers.** Consume suspects one at a time and run the investigation described above.
   `flakelab.lab.workers` sets how many run at once, and `flakelab.lab.enabled=false` turns them off
   for an instance that should only take uploads. The lab clones from
   `flakelab.lab.repo-url-template` (default `https://github.com/{repo}.git`).

Delivery is at least once and both consumers are idempotent: a repeated run event finds no new
suspects, and a repeated suspect that already has a verdict is skipped. An event that still fails
after three tries goes to a dead letter topic (`flakelab.runs.dlt`, `flakelab.suspects.dlt`).

`SuspectPipelineTest` checks the flow with the lab mocked out, and `RerunLabEndToEndTest` now starts
from two CI uploads and waits for the verdict, with nothing in between triggered by hand.

### Load test

`mvn verify -Pload` runs `IngestLoadTest` on its own (the normal build skips it). It uploads two
runs of 2,000 tests a second for a minute, over three times the planned peak of 1,200 results a
second, while a stubbed rerun lab handles a suspect only every two seconds. It writes upload
latency percentiles and a per-second table of the backlog to `target/load-report.txt`.

One run on a laptop-class cloud container (Testcontainers Postgres 17 and Kafka 4.1):

| | |
|---|---|
| Upload latency (120 runs of 2,000 tests) | p50 49 ms, p95 65 ms, p99 82 ms, max 326 ms, none failed |
| Run stored → suspect recorded (relay, Kafka, analyzer) | p50 142 ms, p95 240 ms |
| Suspects waiting for the lab | grew by one every two seconds to 31 at the end of the uploads, then drained; the last verdict came at 121 s |

Upload latency didn't move while the lab's backlog grew and drained, and the outbox never had a run
waiting longer than the next relay pass.

## Status

Phase 1 (core ingest and detection), Phase 2 (the rerun lab: isolation, shuffled order, verdicts
and polluter search), Phase 3 (the parallel experiment and the concurrency verdict) and Phase 4
(Kafka between ingest and processing) are done. Phase 5 adds the Redis-backed "known flake?" lookup
and alerts.
