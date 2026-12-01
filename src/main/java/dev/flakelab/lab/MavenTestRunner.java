package dev.flakelab.lab;

import dev.flakelab.ingest.JunitReportParser;
import dev.flakelab.ingest.ReportedTest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

@Component
public class MavenTestRunner {

  private static final int OUTPUT_LINES_IN_ERRORS = 40;

  private final JunitReportParser reportParser;
  private final Duration timeout;

  public MavenTestRunner(JunitReportParser reportParser, LabProperties properties) {
    this.reportParser = reportParser;
    this.timeout = properties.testTimeout();
  }

  /**
   * Runs one test method with Surefire and reads its outcome from the XML report. A test that is
   * still running when the timeout hits is a {@code TIMED_OUT} outcome, not an error.
   */
  public TestOutcome run(Workspace workspace, TestCase test) {
    String reportName = "TEST-" + test.className() + ".xml";
    deleteReports(workspace.dir(), reportName);

    Subprocess.Result result;
    try {
      result = Subprocess.run(workspace.dir(), mavenCommand(workspace.dir(), test), timeout);
    } catch (IOException e) {
      throw new TestRunFailedException("Could not start Maven for " + test, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new TestRunFailedException("Interrupted while running " + test, e);
    }

    if (result.timedOut()) {
      return TestOutcome.timedOut(timeout);
    }
    ReportedTest reported =
        findReports(workspace.dir(), reportName).stream()
            .flatMap(report -> parse(report).stream())
            .filter(t -> t.className().equals(test.className()))
            .filter(t -> t.name().equals(test.methodName()))
            .findFirst()
            .orElseThrow(() ->
                new TestRunFailedException(
                    "Maven did not run " + test + ":\n" + tail(result.output())));

    return outcome(test, reported);
  }

  // Retries configured on the plugin in a project's pom beat the -D flag, and Surefire then reports
  // a test that failed and passed on retry as passed. The first attempt is the real outcome.
  private static TestOutcome outcome(TestCase test, ReportedTest reported) {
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

  private static List<String> mavenCommand(Path projectDir, TestCase test) {
    // the wrapper pins the Maven version the project expects
    String maven = Files.isExecutable(projectDir.resolve("mvnw")) ? "./mvnw" : "mvn";
    return List.of(
        maven,
        "--batch-mode",
        "test",
        "-Dtest=" + test.surefireFilter(),
        // multi-module builds: modules without the test must not fail the build
        "-Dsurefire.failIfNoSpecifiedTests=false",
        "-Dsurefire.rerunFailingTestsCount=0");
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
