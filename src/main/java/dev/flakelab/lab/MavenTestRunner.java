package dev.flakelab.lab;

import dev.flakelab.ingest.JunitReportParser;
import dev.flakelab.ingest.ReportedTest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

@Component
public class MavenTestRunner {

  private static final int OUTPUT_LINES_IN_ERRORS = 40;
  private static final String LISTED_ORDER = "flakelab.replay.ListedOrder";

  private final JunitReportParser reportParser;
  private final Duration timeout;

  private record Execution(boolean timedOut, List<ReportedTest> tests, String output) {}

  public MavenTestRunner(JunitReportParser reportParser, LabProperties properties) {
    this.reportParser = reportParser;
    this.timeout = properties.testTimeout();
  }

  /**
   * Runs one test method with Surefire and reads its outcome from the XML report. A test that is
   * still running when the timeout hits is a {@code TIMED_OUT} outcome, not an error.
   */
  public TestOutcome run(Workspace workspace, TestCase test) {
    Execution execution = execute(workspace, test, test.surefireFilter(), List.of());
    return execution.timedOut() ? TestOutcome.timedOut(timeout) : outcomeOf(test, execution);
  }

  /**
   * Runs every test in the suspect's class, in an order JUnit shuffles with the given seed. The
   * same seed gives the same order again, so a failing order can be replayed. A class that uses
   * {@code @TestMethodOrder} keeps its own order.
   */
  public Attempt runShuffled(Workspace workspace, TestCase suspect, long seed) {
    Execution execution =
        execute(
            workspace,
            suspect,
            suspect.className(),
            List.of(
                "-Djunit.jupiter.testmethod.order.default=org.junit.jupiter.api.MethodOrderer$Random",
                "-Djunit.jupiter.execution.order.random.seed=" + seed));
    if (execution.timedOut()) {
      return new Attempt(TestOutcome.timedOut(timeout), seed, List.of());
    }
    List<String> order = execution.tests().stream().map(ReportedTest::name).toList();
    return new Attempt(outcomeOf(suspect, execution), seed, order);
  }

  /**
   * Runs every test in the suspect's class at the same time, on {@code threads} threads in one JVM,
   * using JUnit's parallel execution. Tests or classes marked {@code @Execution(SAME_THREAD)} or
   * {@code @Isolated} still run alone, as the project asked.
   */
  public Attempt runParallel(Workspace workspace, TestCase suspect, int threads) {
    Execution execution =
        execute(
            workspace,
            suspect,
            suspect.className(),
            List.of(
                "-Djunit.jupiter.execution.parallel.enabled=true",
                "-Djunit.jupiter.execution.parallel.mode.default=concurrent",
                "-Djunit.jupiter.execution.parallel.config.strategy=fixed",
                "-Djunit.jupiter.execution.parallel.config.fixed.parallelism=" + threads));
    TestOutcome outcome =
        execution.timedOut() ? TestOutcome.timedOut(timeout) : outcomeOf(suspect, execution);
    return new Attempt(outcome, null, List.of());
  }

  /**
   * Runs exactly {@code before}, in that order, and then the victim, all in one JVM. Used to replay
   * part of a failing order. JUnit has no built-in way to take an order from outside, so this adds
   * a small {@code MethodOrderer} to the checked-out project's test sources first.
   */
  public Attempt runInOrder(Workspace workspace, TestCase victim, List<String> before) {
    installListedOrder(workspace, victim);
    List<String> order = new ArrayList<>(before);
    order.add(victim.methodName());

    Execution execution =
        execute(
            workspace,
            victim,
            victim.className() + "#" + String.join("+", order),
            List.of(
                "-Djunit.jupiter.testmethod.order.default=" + LISTED_ORDER,
                "-Dflakelab.order=" + String.join(",", order)));
    if (execution.timedOut()) {
      return new Attempt(TestOutcome.timedOut(timeout), null, order);
    }
    List<String> ran = execution.tests().stream().map(ReportedTest::name).toList();
    return new Attempt(outcomeOf(victim, execution), null, ran);
  }

  // Next to the victim's own source, so it is compiled into the same module's test classes.
  private static void installListedOrder(Workspace workspace, TestCase victim) {
    String topLevelClass = victim.className().split("\\$")[0];
    Path relativeSource = Path.of(topLevelClass.replace('.', '/') + ".java");
    Path source =
        findFile(workspace.dir(), relativeSource)
            .orElseThrow(() ->
                new TestRunFailedException("Can't find the Java source of " + victim.className()));
    Path sourceRoot = source;
    for (int i = 0; i < relativeSource.getNameCount(); i++) {
      sourceRoot = sourceRoot.getParent();
    }

    Path orderer = sourceRoot.resolve(LISTED_ORDER.replace('.', '/') + ".java");
    if (Files.exists(orderer)) {
      return;
    }
    try (InputStream in = MavenTestRunner.class.getResourceAsStream("/lab/ListedOrder.java")) {
      Files.createDirectories(orderer.getParent());
      Files.copy(in, orderer);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not add " + orderer, e);
    }
  }

  private static Optional<Path> findFile(Path dir, Path relative) {
    try (Stream<Path> files = Files.walk(dir)) {
      return files.filter(f -> f.endsWith(relative)).findFirst();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private Execution execute(
      Workspace workspace, TestCase test, String surefireFilter, List<String> extraArgs) {
    String reportName = "TEST-" + test.className() + ".xml";
    deleteReports(workspace.dir(), reportName);

    List<String> command = mavenCommand(workspace.dir(), surefireFilter);
    command.addAll(extraArgs);
    Subprocess.Result result;
    try {
      result = Subprocess.run(workspace.dir(), command, timeout);
    } catch (IOException e) {
      throw new TestRunFailedException("Could not start Maven for " + test, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new TestRunFailedException("Interrupted while running " + test, e);
    }

    if (result.timedOut()) {
      return new Execution(true, List.of(), result.output());
    }
    List<ReportedTest> tests =
        findReports(workspace.dir(), reportName).stream()
            .flatMap(report -> parse(report).stream())
            .filter(t -> t.className().equals(test.className()))
            .toList();
    return new Execution(false, tests, result.output());
  }

  // Retries configured on the plugin in a project's pom beat the -D flag, and Surefire then reports
  // a test that failed and passed on retry as passed. The first attempt is the real outcome.
  private static TestOutcome outcomeOf(TestCase test, Execution execution) {
    ReportedTest reported =
        execution.tests().stream()
            .filter(t -> t.name().equals(test.methodName()))
            .findFirst()
            .orElseThrow(() ->
                new TestRunFailedException(
                    "Maven did not run " + test + ":\n" + tail(execution.output())));

    String message =
        reported.firstAttempt() == reported.status()
            ? reported.failureMessage()
            : "Failed, then passed when Surefire retried it";
    TestOutcome.Status status =
        switch (reported.firstAttempt()) {
          case PASSED -> TestOutcome.Status.PASSED;
          case FAILED -> TestOutcome.Status.FAILED;
          case ERROR -> TestOutcome.Status.ERROR;
          case SKIPPED -> throw new TestRunFailedException(test + " is skipped by the project");
        };
    return new TestOutcome(status, reported.duration(), message);
  }

  private static List<String> mavenCommand(Path projectDir, String surefireFilter) {
    // the wrapper pins the Maven version the project expects
    String maven = Files.isExecutable(projectDir.resolve("mvnw")) ? "./mvnw" : "mvn";
    return new ArrayList<>(
        List.of(
            maven,
            "--batch-mode",
            "test",
            "-Dtest=" + surefireFilter,
            // multi-module builds: modules without the test must not fail the build
            "-Dsurefire.failIfNoSpecifiedTests=false",
            "-Dsurefire.rerunFailingTestsCount=0"));
  }

  private List<ReportedTest> parse(Path report) {
    try (InputStream in = Files.newInputStream(report)) {
      return reportParser.parse(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void deleteReports(Path projectDir, String reportName) {
    for (Path report : findReports(projectDir, reportName)) {
      try {
        Files.delete(report);
      } catch (IOException e) {
        throw new UncheckedIOException("Could not delete old report " + report, e);
      }
    }
  }

  private static List<Path> findReports(Path projectDir, String reportName) {
    try (Stream<Path> files = Files.walk(projectDir)) {
      return files
          .filter(f -> f.getFileName().toString().equals(reportName))
          .filter(f -> f.getParent().endsWith("surefire-reports"))
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String tail(String output) {
    List<String> lines = output.lines().toList();
    return String.join(
        "\n", lines.subList(Math.max(0, lines.size() - OUTPUT_LINES_IN_ERRORS), lines.size()));
  }
}
