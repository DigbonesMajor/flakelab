# flakelab
Finds flaky tests in your JVM CI runs and diagnoses why they fail: timing, test order, or concurrency.

## Running it locally

You need Java 21, Maven and Docker.

```sh
docker compose up -d        # Postgres on :5432 (user/password flakelab), Kafka on :9092, Redis on :6379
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

## Asking whether a failing test is a known flake

CI can ask, while a run is still going, whether a test that just failed is a known flake:

```sh
curl "http://localhost:8080/api/known-flakes?repo=acme/payments&className=dev.example.CheckoutTest&testName=chargesCardOnce"
```

```json
{"known": true, "flakyCommits": 4, "lastFlakyAt": "2026-12-02T09:14:03Z",
 "lastFlakyCommit": "9f2c1e7", "latestVerdict": "ORDER_DEPENDENT"}
```

A test is `known` when it was flaky on some commit in the last 30 days
(`flakelab.known-flakes.forget-after`). A test that was never flaky gets `known: false` and zeros.

The answer comes from `test_flakiness`, a rollup with one row per test that has ever been flaky. The
analyzer updates it in the same statement that records a suspect, and the rerun lab in the same
statement that stores a verdict, so it never disagrees with them. Redis caches rows for 10 minutes,
including "never flaky" answers, and an entry is dropped as soon as its test turns flaky again or
gets a new verdict. Redis is optional: if it is down or slow (100 ms timeout), the lookup reads
Postgres and leaves Redis alone for 10 seconds before trying again.

## Alerts

When a test has been flaky on 3 commits within 7 days, FlakeLab raises an alert, and then stays
quiet about that test for another 7 days (`flakelab.alerts.flaky-commits`, `flakelab.alerts.window`).
Alerts are written in the analyzer's transaction and sent by a background job, like the run
outbox, to every configured channel:

```yaml
flakelab:
  alerts:
    slack:
      webhook-url: https://hooks.slack.com/services/...
    email:
      to: oncall@example.com,qa@example.com   # also set spring.mail.host
```

All instances together send at most 20 alerts a minute (`flakelab.alerts.max-per-minute`), counted
in Redis, so a commit that breaks fifty tests at once doesn't flood the channel. A failed send is
tried again after 1, 2, 4 … 64 minutes, eight tries in all. With no channel configured, alerts wait
in the `alerts` table.

`KnownFlakeLookupTest`, `RedisOutageTest` and `FlakeAlertTest` cover this end to end, the last one
against a stand-in Slack webhook that fails twice before it accepts.

### Lookup load test

`mvn verify -Pload` also runs `KnownFlakeLoadWithRedisTest` and `KnownFlakeLoadWithoutRedisTest`.
Each asks about 10,000 tests (half flaky) at 1,000 lookups a second for a minute, once with Postgres
otherwise idle and once while CI uploads 2,400 results a second, against a rollup of 205,000 rows.
They write `target/known-flake-load-*.txt`.

One run on the same cloud container as the ingest load test:

| | p50 | p95 | p99 | Lookups that reached Postgres |
|---|---|---|---|---|
| Postgres only, idle | 1.08 ms | 3.22 ms | 7.52 ms | 59,997 of 60,000 |
| Postgres only, during uploads | 1.11 ms | 2.94 ms | 7.13 ms | 59,993 |
| Redis in front, idle | 1.15 ms | 3.78 ms | 8.44 ms | 10,362 |
| Redis in front, during uploads | 1.03 ms | 5.22 ms | 11.98 ms | 9,981 |

At this scale Redis doesn't make the lookup faster: a primary-key read from a small, hot table takes
well under a millisecond in Postgres too, and most of the 1 ms is HTTP and Spring. What Redis does
is take five in six lookups off Postgres, which is the one dependency everything else needs.

## Dashboard

Open `http://localhost:8080/` for the worst offenders in a repository: how many commits a flaky test
hit, the share per day, why the tests are flaky (their latest verdict), and the flakiest tests with
the polluter when the lab found one. Click a test for every commit it was flaky on.

The page is plain HTML and JavaScript served by the app, with no build step and nothing loaded from
a CDN, so it works on a network with no internet access. It reads these endpoints, which take
`repo` and `days` (1 to 90, default 30):

| Endpoint | Answers |
|---|---|
| `GET /api/dashboard/repos` | Repositories with at least one flaky test |
| `GET /api/dashboard/summary` | Commits built, commits hit by a flaky test, flaky tests by latest verdict |
| `GET /api/dashboard/trend` | The same commit counts for every UTC day in the window, zeros included |
| `GET /api/dashboard/flakiest` | Tests ranked by flaky commits in the window (`limit`, default 20) |
| `GET /api/dashboard/history` | Every commit one test was flaky on, newest first, with that commit's verdict |

A window of N days is today and the N - 1 days before it in UTC, the same for every endpoint, so
the summary and the daily trend add up. Tests are ranked by how many commits they were flaky on
inside the window, not by a failure rate: a rate needs a count of every run of every test, and the
count of commits hit is what a team feels.

`DashboardTest` covers the endpoints. On 900,000 runs (200 repositories, 90 days) every query takes
under 4 ms with Postgres alone, so the dashboard isn't cached.

## Running on Kubernetes

The same jar runs in three roles, picked by Spring profile, so each can scale on its own:

| Deployment | Profile | Does | Scales |
|---|---|---|---|
| `flakelab-api` | `api` | uploads, lookups, dashboard, run relay, alert sender | 2 replicas |
| `flakelab-analyzer` | `analyzer` | turns run events into suspects | 2 replicas |
| `flakelab-lab` | `lab` | one investigation per pod (image with Maven and git) | 0 to 12, by Kafka lag (KEDA) |

With no profile, one process does everything, as before. To try it on kind:

```sh
docker build --target app -t flakelab:dev .
docker build --target lab -t flakelab-lab:dev .
kind create cluster && kind load docker-image flakelab:dev flakelab-lab:dev
helm install keda kedacore/keda --namespace keda --create-namespace
kubectl apply -k deploy/k8s/local
```

`deploy/k8s/base` has the three deployments and the KEDA ScaledObject; `deploy/k8s/local` adds
single-node Postgres, Kafka and Redis. The `kubernetes` CI job does the above and runs
`deploy/k8s/smoke-test.sh`: the idle lab goes to zero pods, a flaky upload is analyzed, and KEDA
starts a lab pod for it.

## Status

Phases 1 to 7 are done: core ingest and detection, the rerun lab (isolation, shuffled order,
verdicts and polluter search), the parallel experiment and the concurrency verdict, Kafka between
ingest and processing, the known-flake lookup with Redis and alerts, the dashboard, and separate
Kubernetes deployments with the rerun lab scaled by Kafka lag.
