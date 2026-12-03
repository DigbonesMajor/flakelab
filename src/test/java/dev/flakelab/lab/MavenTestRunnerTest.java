package dev.flakelab.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.flakelab.ingest.JunitReportParser;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.FileSystemUtils;

class MavenTestRunnerTest {

  private static final String SAMPLE_TEST = "dev.example.SampleTest";
  private static final String SHARED_STATE_TEST = "dev.example.SharedStateTest";
  private static final String RUNS_TOGETHER_TEST = "dev.example.RunsTogetherTest";

  @TempDir static Path projectDir;

  private static Workspace workspace;

  private final MavenTestRunner runner = runnerWithTimeout(Duration.ofMinutes(2));

  @BeforeAll
  static void copySampleProject() throws Exception {
    FileSystemUtils.copyRecursively(Path.of("src/test/resources/sample-project"), projectDir);
    workspace = new Workspace(projectDir, "0".repeat(40));
  }

  @Test
  void passingTest() {
    TestOutcome outcome = runner.run(workspace, new TestCase(SAMPLE_TEST, "passes"));

    assertThat(outcome.status()).isEqualTo(TestOutcome.Status.PASSED);
    assertThat(outcome.failureMessage()).isNull();
  }

  @Test
  void failingAssertion() {
    TestOutcome outcome = runner.run(workspace, new TestCase(SAMPLE_TEST, "fails"));

    assertThat(outcome.status()).isEqualTo(TestOutcome.Status.FAILED);
    assertThat(outcome.failureMessage()).contains("expected: <3> but was: <2>");
  }

  @Test
  void projectsOwnRerunSettingCannotHideAFailure() {
    TestOutcome outcome = runner.run(workspace, new TestCase(SAMPLE_TEST, "failsOnlyTheFirstTime"));

    assertThat(outcome.status()).isEqualTo(TestOutcome.Status.FAILED);
    assertThat(outcome.failureMessage()).contains("retried");
  }

  @Test
  void unexpectedExceptionIsAnError() {
    TestOutcome outcome = runner.run(workspace, new TestCase(SAMPLE_TEST, "throwsException"));

    assertThat(outcome.status()).isEqualTo(TestOutcome.Status.ERROR);
    assertThat(outcome.failureMessage()).isEqualTo("boom");
  }

  @Test
  void hangingTestTimesOut() {
    runner.run(workspace, new TestCase(SAMPLE_TEST, "passes"));

    TestOutcome outcome =
        runnerWithTimeout(Duration.ofSeconds(10))
            .run(workspace, new TestCase(SAMPLE_TEST, "hangs"));

    assertThat(outcome.status()).isEqualTo(TestOutcome.Status.TIMED_OUT);
  }

  @Test
  void testThatDoesNotExistIsNotAnOutcome() {
    assertThatThrownBy(() -> runner.run(workspace, new TestCase(SAMPLE_TEST, "noSuchTest")))
        .isInstanceOf(TestRunFailedException.class)
        .hasMessageContaining("did not run");
  }

  @Test
  void disabledTestCannotBeRerun() {
    assertThatThrownBy(() -> runner.run(workspace, new TestCase(SAMPLE_TEST, "disabled")))
        .isInstanceOf(TestRunFailedException.class)
        .hasMessageContaining("skipped");
  }

  @Test
  void replaysTheGivenOrderThenTheVictim() {
    TestCase victim = new TestCase(SHARED_STATE_TEST, "expectsAnEmptyCache");

    Attempt polluted =
        runner.runInOrder(workspace, victim, List.of("readsConfig", "addsToTheCache"));
    Attempt clean = runner.runInOrder(workspace, victim, List.of());
    Attempt unrelated = runner.runInOrder(workspace, victim, List.of("parsesDates", "readsConfig"));

    assertThat(polluted.outcome().status()).isEqualTo(TestOutcome.Status.FAILED);
    assertThat(polluted.testOrder())
        .containsExactly("readsConfig", "addsToTheCache", "expectsAnEmptyCache");
    assertThat(clean.outcome().status()).isEqualTo(TestOutcome.Status.PASSED);
    assertThat(unrelated.outcome().status()).isEqualTo(TestOutcome.Status.PASSED);
    assertThat(unrelated.testOrder())
        .containsExactly("parsesDates", "readsConfig", "expectsAnEmptyCache");
  }

  @Test
  void parallelRunStartsTheClassesTestsAtTheSameTime() {
    TestCase suspect = new TestCase(RUNS_TOGETHER_TEST, "meetsTheOther");

    Attempt parallel = runner.runParallel(workspace, suspect, 2);
    Attempt oneAtATime = runner.runShuffled(workspace, suspect, 1);

    assertThat(parallel.outcome().status()).isEqualTo(TestOutcome.Status.PASSED);
    assertThat(oneAtATime.outcome().status()).isEqualTo(TestOutcome.Status.ERROR);
  }

  @Test
  void refusesSurefirePatternSyntaxInNames() {
    assertThatThrownBy(() -> new TestCase("dev.example.*", "passes"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TestCase(SAMPLE_TEST, "passes,fails"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static MavenTestRunner runnerWithTimeout(Duration timeout) {
    return new MavenTestRunner(
        new JunitReportParser(),
        new LabProperties(Path.of("unused"), Duration.ZERO, timeout, 1, 1, 1, 1, 1, Duration.ZERO));
  }
}
