package dev.flakelab.lab;

import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

@Component
public class IsolationExperiment {

  private final GitCheckout checkout;
  private final MavenTestRunner runner;
  private final RerunStore store;
  private final int runs;
  private final Duration timeLimit;

  public IsolationExperiment(
      GitCheckout checkout, MavenTestRunner runner, RerunStore store, LabProperties properties) {
    this.checkout = checkout;
    this.runner = runner;
    this.store = store;
    this.runs = properties.isolationRuns();
    this.timeLimit = properties.experimentTimeLimit();
  }

  /**
   * Runs the suspect on its own, again and again, recording each attempt as it finishes. Every
   * attempt is a new Maven and JVM, so nothing held in memory carries over from the one before.
   * Stops early once the time limit has passed, but always makes at least one attempt.
   *
   * @return the experiment id
   */
  public long run(Suspect suspect) {
    long experimentId = store.startExperiment(suspect, ExperimentKind.ISOLATION);
    try (Workspace workspace = checkout.checkout(suspect.repoUrl(), suspect.commitSha())) {
      Instant deadline = Instant.now().plus(timeLimit);
      for (int attempt = 1; attempt <= runs; attempt++) {
        if (attempt > 1 && Instant.now().isAfter(deadline)) {
          break;
        }
        store.recordAttempt(experimentId, attempt, runner.run(workspace, suspect.test()));
      }
    } catch (RuntimeException e) {
      store.finishExperiment(experimentId, e.getMessage());
      throw e;
    }
    store.finishExperiment(experimentId, null);
    return experimentId;
  }
}
