package dev.flakelab.load;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import dev.flakelab.TestInfrastructure;
import dev.flakelab.verdict.Investigator;
import dev.flakelab.verdict.Verdict;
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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Uploads CI runs at a fixed rate, well above the planned peak, while the rerun lab is far slower
 * than the uploads. Shows the upload latency staying flat while suspects pile up and then drain.
 *
 * <p>Run it with {@code mvn verify -Pload}. It writes its numbers to target/load-report.txt.
 */
@Tag("load")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "flakelab.lab.workers=1")
@Import(TestInfrastructure.class)
class IngestLoadTest {

  // The plan's peak is 1,200 test results a second; this offers 4,000.
  private static final int RUNS_PER_SECOND = 2;
  private static final int TESTS_PER_RUN = 2_000;
  private static final Duration UPLOAD_FOR = Duration.ofSeconds(60);
  // Every second run makes one test flaky, so the lab gets a suspect a second and handles one
  // every two seconds.
  private static final Duration LAB_TIME_PER_SUSPECT = Duration.ofSeconds(2);

  private static final String REPO = "acme/monolith";

  @LocalServerPort int port;
  @Autowired JdbcClient jdbc;

  @MockitoBean Investigator investigator;

  @BeforeEach
  void slowLab() {
    doAnswer(
            invocation -> {
              Thread.sleep(LAB_TIME_PER_SUSPECT);
              return new Verdict.NotReproduced(0);
            })
        .when(investigator)
        .investigate(any());
  }

  @Test
  void uploadsStayFastWhileTheLabCatchesUp() throws Exception {
    RestClient api = RestClient.create("http://localhost:" + port);
    int totalRuns = RUNS_PER_SECOND * (int) UPLOAD_FOR.toSeconds();
    List<Long> latenciesMillis = Collections.synchronizedList(new ArrayList<>());
    ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
    List<Sample> samples = Collections.synchronizedList(new ArrayList<>());

    long start = System.nanoTime();
    ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor();
    sampler.scheduleAtFixedRate(() -> samples.add(sample(start)), 0, 1, TimeUnit.SECONDS);

    // Open loop: each upload starts on its own schedule, whether or not earlier ones are done, and
    // its latency counts from when it was due. Waiting for the previous response would hide a
    // slow API by sending less.
    try (ExecutorService uploads = Executors.newVirtualThreadPerTaskExecutor()) {
      long interval = TimeUnit.SECONDS.toNanos(1) / RUNS_PER_SECOND;
      for (int run = 0; run < totalRuns; run++) {
        long due = start + run * interval;
        long wait = due - System.nanoTime();
        if (wait > 0) {
          TimeUnit.NANOSECONDS.sleep(wait);
        }
        int runNumber = run;
        uploads.submit(() -> {
          try {
            upload(api, runNumber);
            latenciesMillis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - due));
          } catch (Exception | Error e) {
            errors.add(e.toString());
          }
        });
      }
    }
    Duration uploading = Duration.ofNanos(System.nanoTime() - start);
    assertThat(errors).isEmpty();

    int expectedSuspects = totalRuns / 2;
    await()
        .atMost(Duration.ofMinutes(10))
        .pollInterval(Duration.ofSeconds(1))
        .until(() -> investigated() == expectedSuspects);
    Duration drained = Duration.ofNanos(System.nanoTime() - start);
    sampler.shutdownNow();

    Report report =
        new Report(
            totalRuns,
            uploading,
            drained,
            percentiles(latenciesMillis),
            errors.size(),
            percentiles(analysisLatenciesMillis()),
            samples);
    Files.writeString(Path.of("target/load-report.txt"), report.toString());
    System.out.println(report);

    assertThat(latenciesMillis).hasSize(totalRuns);
    assertThat(report.uploadMillis().p95()).isLessThan(1_000);
    assertThat(investigated()).isEqualTo(expectedSuspects);
  }

  private void upload(RestClient api, int run) {
    int commit = run / 2;
    boolean failing = run % 2 == 1;
    HttpHeaders xml = new HttpHeaders();
    xml.setContentType(MediaType.APPLICATION_XML);
    xml.setContentDispositionFormData("reports", "TEST-all.xml");
    MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
    body.add("repo", REPO);
    body.add("commit", "commit-%05d".formatted(commit));
    body.add("runId", "ci-%05d".formatted(run));
    body.add("reports", new HttpEntity<>(report(failing ? commit % TESTS_PER_RUN : -1), xml));
    api.post()
        .uri("/api/runs")
        .contentType(MediaType.MULTIPART_FORM_DATA)
        .body(body)
        .retrieve()
        .toBodilessEntity();
  }

  private static String report(int failingTest) {
    StringBuilder xml = new StringBuilder("<testsuite>\n");
    for (int test = 0; test < TESTS_PER_RUN; test++) {
      xml.append(
          "<testcase classname=\"dev.example.Module%03dTest\" name=\"case%04d\" time=\"0.012\">"
              .formatted(test / 20, test));
      if (test == failingTest) {
        xml.append("<failure message=\"expected: &lt;1&gt; but was: &lt;2&gt;\"/>");
      }
      xml.append("</testcase>\n");
    }
    return xml.append("</testsuite>\n").toString();
  }

  private Sample sample(long start) {
    return jdbc.sql(
            """
            select (select count(*) from runs where published_at is null) as unpublished,
                   (select count(*) from suspects) as suspects,
                   (select count(*) from suspects where investigated_at is null) as waiting
            """)
        .query((rs, row) ->
            new Sample(
                TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start),
                rs.getLong("unpublished"),
                rs.getLong("suspects"),
                rs.getLong("waiting")))
        .single();
  }

  private long investigated() {
    return jdbc.sql("select count(*) from suspects where investigated_at is not null")
        .query(Long.class)
        .single();
  }

  // From the failing run being stored to its suspect being recorded: relay, Kafka and analyzer.
  private List<Long> analysisLatenciesMillis() {
    return jdbc.sql(
            """
            select (extract(epoch from s.found_at - r.received_at) * 1000)::bigint
            from suspects s join runs r on r.id = s.found_in_run_id
            """)
        .query(Long.class)
        .list();
  }

  private static Percentiles percentiles(List<Long> values) {
    List<Long> sorted = values.stream().sorted().toList();
    return new Percentiles(at(sorted, 0.50), at(sorted, 0.95), at(sorted, 0.99), sorted.getLast());
  }

  private static long at(List<Long> sorted, double percentile) {
    return sorted.get((int) Math.ceil(percentile * sorted.size()) - 1);
  }

  record Percentiles(long p50, long p95, long p99, long max) {
    @Override
    public String toString() {
      return "p50 %d ms, p95 %d ms, p99 %d ms, max %d ms".formatted(p50, p95, p99, max);
    }
  }

  record Sample(long second, long unpublishedRuns, long suspects, long waitingForLab) {}

  record Report(
      int runs,
      Duration uploading,
      Duration drained,
      Percentiles uploadMillis,
      int failedUploads,
      Percentiles analysisMillis,
      List<Sample> samples) {

    @Override
    public String toString() {
      StringBuilder text =
          new StringBuilder()
              .append(
                  "Uploaded %d runs of %d tests in %d s (%d results/s offered)%n"
                      .formatted(
                          runs,
                          TESTS_PER_RUN,
                          uploading.toSeconds(),
                          RUNS_PER_SECOND * TESTS_PER_RUN))
              .append("Upload latency: %s, %d failed%n".formatted(uploadMillis, failedUploads))
              .append("Stored run to suspect recorded: %s%n".formatted(analysisMillis))
              .append("Lab finished the last suspect after %d s%n".formatted(drained.toSeconds()))
              .append("\nsecond  unpublished runs  suspects  waiting for the lab\n");
      synchronized (samples) {
        for (Sample sample : samples) {
          text.append(
              "%6d  %16d  %8d  %19d%n"
                  .formatted(
                      sample.second(),
                      sample.unpublishedRuns(),
                      sample.suspects(),
                      sample.waitingForLab()));
        }
      }
      return text.toString();
    }
  }
}
