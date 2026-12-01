package dev.flakelab.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.FileSystemUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = "flakelab.lab.isolation-runs=3")
@Testcontainers
class IsolationExperimentTest {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

  @TempDir static Path upstream;

  private static String repoUrl;
  private static String commitSha;

  @Autowired IsolationExperiment experiment;
  @Autowired RerunStore store;
  @Autowired JdbcClient jdbc;

  @BeforeAll
  static void commitSampleProject() throws Exception {
    Git git = new Git(Duration.ofSeconds(30));
    FileSystemUtils.copyRecursively(Path.of("src/test/resources/sample-project"), upstream);
    git.run(upstream, "init", "--quiet");
    git.run(upstream, "config", "user.name", "test");
    git.run(upstream, "config", "user.email", "test@example.com");
    git.run(upstream, "add", ".");
    git.run(upstream, "commit", "--quiet", "-m", "sample project");
    repoUrl = upstream.toUri().toString();
    commitSha = git.run(upstream, "rev-parse", "HEAD");
  }

  @Test
  void recordsEveryAttempt() {
    long id = experiment.run(suspect("passes"));

    assertThat(store.attempts(id))
        .extracting(TestOutcome::status)
        .containsExactly(
            TestOutcome.Status.PASSED, TestOutcome.Status.PASSED, TestOutcome.Status.PASSED);
    assertThat(experimentRow(id)).containsEntry("kind", "ISOLATION").containsEntry("error", null);
    assertThat(experimentRow(id).get("finished_at")).isNotNull();
  }

  @Test
  void eachAttemptStartsInAFreshJvm() {
    long id = experiment.run(suspect("failsOnlyTheFirstTime"));

    assertThat(store.attempts(id))
        .extracting(TestOutcome::status)
        .containsOnly(TestOutcome.Status.FAILED)
        .hasSize(3);
  }

  @Test
  void stopsAfterOneAttemptOnceTheTimeLimitHasPassed(
      @Autowired GitCheckout checkout, @Autowired MavenTestRunner runner) {
    LabProperties noTimeLeft =
        new LabProperties(Path.of("unused"), Duration.ZERO, Duration.ZERO, 3, Duration.ZERO);
    IsolationExperiment rushed = new IsolationExperiment(checkout, runner, store, noTimeLeft);

    long id = rushed.run(suspect("passes"));

    assertThat(store.attempts(id)).hasSize(1);
  }

  @Test
  void brokenRunIsRecordedOnTheExperiment() {
    assertThatThrownBy(() -> experiment.run(suspect("noSuchTest")))
        .isInstanceOf(TestRunFailedException.class);

    Map<String, Object> row =
        jdbc.sql("select * from rerun_experiments where test_name = 'noSuchTest'")
            .query()
            .singleRow();
    assertThat((String) row.get("error")).contains("did not run");
    assertThat(row.get("finished_at")).isNotNull();
  }

  private static Suspect suspect(String method) {
    return new Suspect(
        "example/sample", repoUrl, commitSha, new TestCase("dev.example.SampleTest", method));
  }

  private Map<String, Object> experimentRow(long id) {
    return jdbc.sql("select * from rerun_experiments where id = :id")
        .param("id", id)
        .query()
        .singleRow();
  }
}
