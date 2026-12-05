package dev.flakelab.dashboard;

import static dev.flakelab.CiUploads.CLASS_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import dev.flakelab.CiUploads;
import dev.flakelab.TestInfrastructure;
import dev.flakelab.lab.ExperimentKind;
import dev.flakelab.lab.RerunStore;
import dev.flakelab.lab.Suspect;
import dev.flakelab.lab.TestCase;
import dev.flakelab.verdict.ExperimentIds;
import dev.flakelab.verdict.Verdict;
import dev.flakelab.verdict.VerdictStore;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

@SpringBootTest(properties = "flakelab.lab.enabled=false")
@AutoConfigureMockMvc
@Import(TestInfrastructure.class)
class DashboardTest {

  private static final Duration ANALYSIS = Duration.ofSeconds(30);

  @Autowired MockMvc mvc;
  @Autowired MockMvcTester api;
  @Autowired JdbcClient jdbc;
  @Autowired RerunStore experiments;
  @Autowired VerdictStore verdicts;

  @Test
  void testFlakyOnMoreCommitsRanksHigher() throws Exception {
    CiUploads ci = new CiUploads(mvc, "acme/ranking");
    ci.flakyOn("a1", "refundsTwice");
    ci.flakyOn("a2", "chargesCardOnce");
    ci.flakyOn("a3", "chargesCardOnce");
    ci.upload("a4-pass", "a4", "appliesCoupon", true);
    awaitSuspects("acme/ranking", 3);

    List<FlakiestTest> flakiest = flakiest("acme/ranking", 30);

    assertThat(flakiest)
        .extracting(FlakiestTest::testName, FlakiestTest::recentFlakyCommits)
        .containsExactly(tuple("chargesCardOnce", 2), tuple("refundsTwice", 1));
  }

  @Test
  void onlyCommitsInsideTheWindowCountTowardsTheRanking() throws Exception {
    CiUploads ci = new CiUploads(mvc, "acme/window");
    ci.flakyOn("old1", "loadsCart");
    ci.flakyOn("old2", "printsInvoice");
    awaitSuspects("acme/window", 2);
    moveBack("acme/window", List.of("old1", "old2"), 40);
    ci.flakyOn("new1", "loadsCart");
    awaitSuspects("acme/window", 3);

    List<FlakiestTest> flakiest = flakiest("acme/window", 30);

    assertThat(flakiest)
        .singleElement()
        .satisfies(test -> {
          assertThat(test.testName()).isEqualTo("loadsCart");
          assertThat(test.recentFlakyCommits()).isEqualTo(1);
          assertThat(test.flakyCommits()).isEqualTo(2);
        });
    assertThat(summary("acme/window", 30).flakyTests()).isEqualTo(1);
    assertThat(summary("acme/window", 90).flakyTests()).isEqualTo(2);
  }

  @Test
  void trendHasEveryDayOfTheWindowWithTheCommitsHitThatDay() throws Exception {
    CiUploads ci = new CiUploads(mvc, "acme/trend");
    ci.flakyOn("t1", "loadsCart");
    ci.upload("t2-pass", "t2", "loadsCart", true);
    awaitSuspects("acme/trend", 1);
    moveBack("acme/trend", List.of("t1", "t2"), 2);
    ci.flakyOn("t3", "loadsCart");
    ci.flakyOn("t4", "printsInvoice");
    ci.upload("t5-pass", "t5", "loadsCart", true);
    ci.upload("t6-pass", "t6", "loadsCart", true);
    awaitSuspects("acme/trend", 3);

    List<TrendDay> trend = trend("acme/trend", 7);

    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    assertThat(trend).hasSize(7);
    assertThat(trend.getFirst().day()).isEqualTo(today.minusDays(6));
    assertThat(trend)
        .containsSubsequence(new TrendDay(today.minusDays(2), 2, 1), new TrendDay(today, 4, 2));
    assertThat(trend).filteredOn(day -> day.commits() == 0).hasSize(5);

    Summary summary = summary("acme/trend", 7);
    assertThat(summary.commits()).isEqualTo(6);
    assertThat(summary.flakyCommits()).isEqualTo(3);
  }

  @Test
  void flakyTestsAreGroupedByTheirLatestVerdict() throws Exception {
    CiUploads ci = new CiUploads(mvc, "acme/causes");
    ci.flakyOn("c0", "formatsPrice");
    ci.flakyOn("c1", "loadsCart");
    ci.flakyOn("c2", "loadsCart");
    awaitSuspects("acme/causes", 3);
    decide("acme/causes", "c0", "formatsPrice", new Verdict.Timing(4, 20));
    decide("acme/causes", "c1", "loadsCart", new Verdict.Timing(1, 20));
    decide(
        "acme/causes",
        "c2",
        "loadsCart",
        new Verdict.OrderDependent(
            3, 20, List.of(42L), List.of("setsGermanLocale"), Optional.of("setsGermanLocale")));

    assertThat(summary("acme/causes", 30).causes())
        .containsExactlyInAnyOrder(
            new CauseCount("TIMING", 1), new CauseCount("ORDER_DEPENDENT", 1));
    assertThat(flakiest("acme/causes", 30).getFirst())
        .extracting(FlakiestTest::latestVerdict, FlakiestTest::polluter)
        .containsExactly("ORDER_DEPENDENT", "setsGermanLocale");
    assertThat(history("acme/causes", "loadsCart"))
        .extracting(FlakyCommit::commitSha, FlakyCommit::verdict)
        .containsExactly(tuple("c2", "ORDER_DEPENDENT"), tuple("c1", "TIMING"));
  }

  @Test
  void testsTheLabHasNotLookedAtYetArePending() throws Exception {
    new CiUploads(mvc, "acme/pending").flakyOn("p1", "loadsCart");
    awaitSuspects("acme/pending", 1);

    assertThat(summary("acme/pending", 30).causes()).containsExactly(new CauseCount("PENDING", 1));
    assertThat(api.get().uri("/api/dashboard/repos").exchange())
        .hasStatusOk()
        .bodyJson()
        .convertTo(String[].class)
        .satisfies(repos -> assertThat(repos).contains("acme/pending"));
  }

  @Test
  void windowLongerThanNinetyDaysIsRejected() {
    assertThat(
            api.get()
                .uri("/api/dashboard/flakiest")
                .param("repo", "acme/any")
                .param("days", "365")
                .exchange())
        .hasStatus(400);
  }

  @Test
  void pageIsServedAtTheRoot() {
    assertThat(api.get().uri("/index.html").exchange())
        .hasStatusOk()
        .bodyText()
        .contains("<title>FlakeLab</title>");
  }

  private void decide(String repo, String commit, String testName, Verdict verdict) {
    Suspect suspect = new Suspect(repo, "unused", commit, new TestCase(CLASS_NAME, testName));
    long isolation = experiments.startExperiment(suspect, ExperimentKind.ISOLATION);
    verdicts.save(suspect, verdict, new ExperimentIds(isolation, null, null, null));
  }

  // Pretends the commits were built some days ago, for runs, suspects and the rollup alike.
  private void moveBack(String repo, List<String> commits, int days) {
    String[] shas = commits.toArray(String[]::new);
    jdbc.sql(
            """
            update runs set received_at = received_at - make_interval(days => :days)
            where repo = :repo and commit_sha = any(:commits)
            """)
        .param("repo", repo)
        .param("commits", shas)
        .param("days", days)
        .update();
    jdbc.sql(
            """
            update suspects set found_at = found_at - make_interval(days => :days)
            where repo = :repo and commit_sha = any(:commits)
            """)
        .param("repo", repo)
        .param("commits", shas)
        .param("days", days)
        .update();
    jdbc.sql(
            """
            update test_flakiness f
            set first_flaky_at = s.first_found, last_flaky_at = s.last_found
            from (select class_name, test_name, min(found_at) as first_found,
                         max(found_at) as last_found
                  from suspects where repo = :repo group by class_name, test_name) s
            where f.repo = :repo and f.class_name = s.class_name and f.test_name = s.test_name
            """)
        .param("repo", repo)
        .update();
  }

  private void awaitSuspects(String repo, int count) {
    await()
        .atMost(ANALYSIS)
        .until(
            () ->
                jdbc.sql("select count(*) from suspects where repo = :repo")
                    .param("repo", repo)
                    .query(Long.class)
                    .single(),
            found -> found == count);
  }

  private List<FlakiestTest> flakiest(String repo, int days) {
    return List.of(get("/api/dashboard/flakiest", repo, days, FlakiestTest[].class));
  }

  private List<TrendDay> trend(String repo, int days) {
    return List.of(get("/api/dashboard/trend", repo, days, TrendDay[].class));
  }

  private Summary summary(String repo, int days) {
    return get("/api/dashboard/summary", repo, days, Summary.class);
  }

  private List<FlakyCommit> history(String repo, String testName) {
    FlakyCommit[] commits =
        api.get()
            .uri("/api/dashboard/history")
            .param("repo", repo)
            .param("className", CLASS_NAME)
            .param("testName", testName)
            .exchange()
            .assertThat()
            .hasStatusOk()
            .bodyJson()
            .convertTo(FlakyCommit[].class)
            .actual();
    return List.of(commits);
  }

  private <T> T get(String path, String repo, int days, Class<T> type) {
    return api.get()
        .uri(path)
        .param("repo", repo)
        .param("days", String.valueOf(days))
        .exchange()
        .assertThat()
        .hasStatusOk()
        .bodyJson()
        .convertTo(type)
        .actual();
  }
}
