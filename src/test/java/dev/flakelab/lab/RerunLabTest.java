package dev.flakelab.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.flakelab.polluter.SearchResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(
    properties = {
      "flakelab.lab.isolation-runs=3",
      "flakelab.lab.shuffled-runs=6",
      "flakelab.lab.parallel-runs=2",
      "flakelab.lab.parallel-threads=2"
    })
@Testcontainers
class RerunLabTest {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

  private static final String SHARED_STATE_TEST = "dev.example.SharedStateTest";

  @TempDir static Path upstream;

  private static String repoUrl;
  private static String commitSha;

  @Autowired RerunLab lab;
  @Autowired RerunStore store;
  @Autowired JdbcClient jdbc;

  @BeforeAll
  static void commitSampleProject() throws Exception {
    commitSha = SampleRepo.createIn(upstream);
    repoUrl = upstream.toUri().toString();
  }

  @Test
  void recordsEveryAttempt() {
    long id = lab.runIsolation(suspect("passes"));

    assertThat(store.attempts(id))
        .extracting(attempt -> attempt.outcome().status())
        .containsExactly(
            TestOutcome.Status.PASSED, TestOutcome.Status.PASSED, TestOutcome.Status.PASSED);
    assertThat(experimentRow(id)).containsEntry("kind", "ISOLATION").containsEntry("error", null);
    assertThat(experimentRow(id).get("finished_at")).isNotNull();
  }

  @Test
  void eachAttemptStartsInAFreshJvm() {
    long id = lab.runIsolation(suspect("failsOnlyTheFirstTime"));

    assertThat(store.attempts(id))
        .extracting(attempt -> attempt.outcome().status())
        .containsOnly(TestOutcome.Status.FAILED)
        .hasSize(3);
  }

  @Test
  void shuffledRunsFailExactlyWhenThePolluterRanFirst() {
    long id = lab.runShuffledOrder(suspect(SHARED_STATE_TEST, "expectsAnEmptyCache"));

    List<Attempt> attempts = store.attempts(id);
    assertThat(attempts).hasSize(6);
    assertThat(attempts).extracting(Attempt::seed).doesNotContainNull().doesNotHaveDuplicates();
    assertThat(attempts.stream().map(Attempt::testOrder).distinct()).hasSizeGreaterThan(1);
    for (Attempt attempt : attempts) {
      List<String> order = attempt.testOrder();
      assertThat(order)
          .containsExactlyInAnyOrder(
              "addsToTheCache",
              "expectsAnEmptyCache",
              "readsConfig",
              "parsesDates",
              "formatsMoney");
      boolean polluterRanFirst =
          order.indexOf("addsToTheCache") < order.indexOf("expectsAnEmptyCache");
      assertThat(attempt.outcome().status())
          .isEqualTo(polluterRanFirst ? TestOutcome.Status.FAILED : TestOutcome.Status.PASSED);
    }
  }

  @Test
  void sameSeedReplaysTheSameOrder(
      @Autowired GitCheckout checkout, @Autowired MavenTestRunner runner) {
    TestCase victim = new TestCase(SHARED_STATE_TEST, "expectsAnEmptyCache");
    try (Workspace workspace = checkout.checkout(repoUrl, commitSha)) {
      Attempt first = runner.runShuffled(workspace, victim, 42);
      Attempt replay = runner.runShuffled(workspace, victim, 42);

      assertThat(replay.testOrder()).isEqualTo(first.testOrder());
      assertThat(replay.outcome().status()).isEqualTo(first.outcome().status());
    }
  }

  @Test
  void polluterSearchRecordsEveryReplay() {
    Suspect victim = suspect(SHARED_STATE_TEST, "expectsAnEmptyCache");

    RerunLab.Experiment<SearchResult> search =
        lab.searchForPolluter(
            victim, List.of("readsConfig", "addsToTheCache", "parsesDates", "formatsMoney"));

    assertThat(search.result()).isEqualTo(new SearchResult.Found("addsToTheCache", 4));
    assertThat(store.attempts(search.id()))
        .extracting(Attempt::testOrder)
        .containsExactly(
            List.of(
                "readsConfig",
                "addsToTheCache",
                "parsesDates",
                "formatsMoney",
                "expectsAnEmptyCache"),
            List.of("readsConfig", "addsToTheCache", "expectsAnEmptyCache"),
            List.of("readsConfig", "expectsAnEmptyCache"),
            List.of("addsToTheCache", "expectsAnEmptyCache"));
  }

  @Test
  void parallelRunsRecordTheSuspectsOutcomeEachTime() {
    long id = lab.runParallel(suspect("dev.example.RunsTogetherTest", "meetsTheOther"));

    assertThat(store.attempts(id))
        .extracting(attempt -> attempt.outcome().status())
        .containsExactly(TestOutcome.Status.PASSED, TestOutcome.Status.PASSED);
    assertThat(experimentRow(id)).containsEntry("kind", "PARALLEL");
  }

  @Test
  void stopsAfterOneAttemptOnceTheTimeLimitHasPassed(
      @Autowired GitCheckout checkout, @Autowired MavenTestRunner runner) {
    LabProperties noTimeLeft =
        new LabProperties(
            Path.of("unused"), Duration.ZERO, Duration.ZERO, 3, 3, 3, 3, 1, Duration.ZERO);
    RerunLab rushed = new RerunLab(checkout, runner, store, noTimeLeft, new Random());

    long id = rushed.runIsolation(suspect("passes"));

    assertThat(store.attempts(id)).hasSize(1);
  }

  @Test
  void brokenRunIsRecordedOnTheExperiment() {
    assertThatThrownBy(() -> lab.runIsolation(suspect("noSuchTest")))
        .isInstanceOf(TestRunFailedException.class);

    Map<String, Object> row =
        jdbc.sql("select * from rerun_experiments where test_name = 'noSuchTest'")
            .query()
            .singleRow();
    assertThat((String) row.get("error")).contains("did not run");
    assertThat(row.get("finished_at")).isNotNull();
  }

  private static Suspect suspect(String method) {
    return suspect("dev.example.SampleTest", method);
  }

  private static Suspect suspect(String className, String method) {
    return new Suspect("example/sample", repoUrl, commitSha, new TestCase(className, method));
  }

  private Map<String, Object> experimentRow(long id) {
    return jdbc.sql("select * from rerun_experiments where id = :id")
        .param("id", id)
        .query()
        .singleRow();
  }
}
