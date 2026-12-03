package dev.flakelab.load;

import static org.assertj.core.api.Assertions.assertThat;

import dev.flakelab.TestInfrastructure;
import dev.flakelab.flakiness.KnownFlake;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisServerCommands.FlushOption;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Asks "is this a known flake?" at a fixed rate, the way CI would after a failing test, and records
 * the latency: once with Postgres otherwise idle, once while CI uploads runs. The two subclasses
 * run it with and without the Redis cache in front of Postgres.
 *
 * <p>Run it with {@code mvn verify -Pload}. It writes target/known-flake-load-*.txt.
 */
@Tag("load")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestInfrastructure.class)
abstract class KnownFlakeLoadTest {

  // The plan expects up to 400,000 lookups a day, about 5 a second on average. This offers 200
  // times that for a minute.
  private static final int LOOKUPS_PER_SECOND = 1_000;
  private static final Duration LOOK_UP_FOR = Duration.ofSeconds(60);
  // Half of the tests CI asks about are flaky, half failed for real and were never flaky.
  private static final int FLAKY_TESTS = 5_000;
  private static final int TESTS_ASKED_ABOUT = 2 * FLAKY_TESTS;
  // Enough rows that the rollup isn't a toy table: 200 repos' worth of flaky tests.
  private static final int OTHER_ROLLUP_ROWS = 200_000;

  // twice the planned peak of 1,200 results a second, to keep Postgres busy
  private static final int UPLOADS_PER_SECOND = 2;
  private static final int TESTS_PER_UPLOAD = 1_200;

  private static final String REPO = "acme/monolith";
  private static final String WARM_UP_REPO = "acme/warm-up";
  private static final int WARM_UP_LOOKUPS = 10_000;

  @LocalServerPort int port;
  @Autowired JdbcClient jdbc;
  @Autowired StringRedisTemplate redis;

  abstract String name();

  @Test
  void lookupLatency() throws Exception {
    seedRollup();
    RestClient api = RestClient.create("http://localhost:" + port);
    warmUp(api);

    String idle = measure(api, "Postgres otherwise idle");
    String busy;
    try (ScheduledExecutorService ci = Executors.newSingleThreadScheduledExecutor()) {
      String report = passingReport();
      AtomicInteger run = new AtomicInteger();
      ci.scheduleAtFixedRate(
          () -> Thread.ofVirtual().start(() -> upload(api, run.incrementAndGet(), report)),
          0,
          TimeUnit.SECONDS.toNanos(1) / UPLOADS_PER_SECOND,
          TimeUnit.NANOSECONDS);
      busy =
          measure(
              api,
              "while CI uploads %d results a second"
                  .formatted(UPLOADS_PER_SECOND * TESTS_PER_UPLOAD));
      ci.shutdownNow();
    }

    String report = name() + "\n" + idle + busy;
    Files.writeString(Path.of("target/known-flake-load-" + name() + ".txt"), report);
    System.out.println(report);
  }

  private String measure(RestClient api, String conditions) throws Exception {
    redis.execute(
        (RedisCallback<Void>)
            connection -> {
              connection.serverCommands().flushAll(FlushOption.ASYNC);
              return null;
            });
    int total = LOOKUPS_PER_SECOND * (int) LOOK_UP_FOR.toSeconds();
    List<Long> latenciesMicros = Collections.synchronizedList(new ArrayList<>(total));
    ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
    long scansBefore = rollupIndexScans();

    long start = System.nanoTime();
    try (ExecutorService lookups = Executors.newVirtualThreadPerTaskExecutor()) {
      long interval = TimeUnit.SECONDS.toNanos(1) / LOOKUPS_PER_SECOND;
      for (int lookup = 0; lookup < total; lookup++) {
        long due = start + lookup * interval;
        long wait = due - System.nanoTime();
        if (wait > 0) {
          TimeUnit.NANOSECONDS.sleep(wait);
        }
        int test = ThreadLocalRandom.current().nextInt(TESTS_ASKED_ABOUT);
        lookups.submit(() -> {
          try {
            KnownFlake answer = lookUp(api, test);
            latenciesMicros.add(TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - due));
            if (answer.known() != test < FLAKY_TESTS) {
              errors.add("wrong answer for test " + test);
            }
          } catch (Exception | Error e) {
            errors.add(e.toString());
          }
        });
      }
    }
    Duration took = Duration.ofNanos(System.nanoTime() - start);
    assertThat(errors).isEmpty();
    assertThat(latenciesMicros).hasSize(total);

    return """
    %s: %d lookups over %d different tests in %d s (%d/s offered)
      latency %s
      %d of them reached Postgres
    """
        .formatted(
            conditions,
            total,
            TESTS_ASKED_ABOUT,
            took.toSeconds(),
            LOOKUPS_PER_SECOND,
            percentiles(latenciesMicros),
            rollupIndexScans() - scansBefore);
  }

  // The JVM, Tomcat and the connection pools warm up on another repo's tests, so the run that goes
  // first isn't slower for it and the measured tests start out of the cache.
  private void warmUp(RestClient api) throws InterruptedException {
    try (ExecutorService lookups = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int lookup = 0; lookup < WARM_UP_LOOKUPS; lookup++) {
        int test = lookup;
        lookups.submit(() -> lookUp(api, WARM_UP_REPO, test));
        Thread.sleep(1);
      }
    }
  }

  private KnownFlake lookUp(RestClient api, int test) {
    return lookUp(api, REPO, test);
  }

  private KnownFlake lookUp(RestClient api, String repo, int test) {
    return api.get()
        .uri(
            "/api/known-flakes?repo={repo}&className={className}&testName={testName}",
            repo,
            "dev.example.Module%03dTest".formatted(test / 20),
            "case%05d".formatted(test))
        .retrieve()
        .body(KnownFlake.class);
  }

  private void seedRollup() {
    jdbc.sql(
            """
            insert into test_flakiness (repo, class_name, test_name, flaky_commits,
                                        first_flaky_at, last_flaky_at, last_flaky_commit,
                                        latest_verdict)
            select :repo, format('dev.example.Module%sTest', lpad((n / 20)::text, 3, '0')),
                   format('case%s', lpad(n::text, 5, '0')), 3,
                   now() - interval '3 days', now() - interval '1 day', 'c0ffee1',
                   'ORDER_DEPENDENT'
            from generate_series(0, :flaky - 1) n
            """)
        .param("repo", REPO)
        .param("flaky", FLAKY_TESTS)
        .update();
    jdbc.sql(
            """
            insert into test_flakiness (repo, class_name, test_name, flaky_commits,
                                        first_flaky_at, last_flaky_at, last_flaky_commit)
            select format('other/repo%s', n % 200), 'dev.example.OtherTest', format('case%s', n),
                   1, now(), now(), 'c0ffee1'
            from generate_series(1, :rows) n
            """)
        .param("rows", OTHER_ROLLUP_ROWS)
        .update();
    jdbc.sql("analyze test_flakiness").update();
  }

  // Statistics reach the cumulative views now and then, not after every query.
  private long rollupIndexScans() throws InterruptedException {
    Thread.sleep(1_000);
    return jdbc.sql(
            """
            select pg_stat_force_next_flush(), idx_scan
            from pg_stat_user_tables
            where relname = 'test_flakiness'
            """)
        .query((rs, row) -> rs.getLong("idx_scan"))
        .single();
  }

  private void upload(RestClient api, int run, String report) {
    HttpHeaders xml = new HttpHeaders();
    xml.setContentType(MediaType.APPLICATION_XML);
    xml.setContentDispositionFormData("reports", "TEST-all.xml");
    MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
    body.add("repo", "acme/uploads");
    body.add("commit", "commit-%05d".formatted(run));
    body.add("runId", "ci-%05d".formatted(run));
    body.add("reports", new HttpEntity<>(report, xml));
    api.post()
        .uri("/api/runs")
        .contentType(MediaType.MULTIPART_FORM_DATA)
        .body(body)
        .retrieve()
        .toBodilessEntity();
  }

  private static String passingReport() {
    StringBuilder xml = new StringBuilder("<testsuite>\n");
    for (int test = 0; test < TESTS_PER_UPLOAD; test++) {
      xml.append(
          "<testcase classname=\"dev.example.Module%03dTest\" name=\"case%04d\" time=\"0.012\"/>%n"
              .formatted(test / 20, test));
    }
    return xml.append("</testsuite>\n").toString();
  }

  private static String percentiles(List<Long> micros) {
    List<Long> sorted = micros.stream().sorted().toList();
    return "p50 %s, p95 %s, p99 %s, max %s"
        .formatted(
            millis(at(sorted, 0.50)),
            millis(at(sorted, 0.95)),
            millis(at(sorted, 0.99)),
            millis(sorted.getLast()));
  }

  private static String millis(long micros) {
    return "%.2f ms".formatted(micros / 1000.0);
  }

  private static long at(List<Long> sorted, double percentile) {
    return sorted.get((int) Math.ceil(percentile * sorted.size()) - 1);
  }
}
