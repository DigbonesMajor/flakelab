package dev.flakelab.lab;

import java.time.Instant;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import org.springframework.stereotype.Component;

@Component
public class RerunLab {

  private final GitCheckout checkout;
  private final MavenTestRunner runner;
  private final RerunStore store;
  private final LabProperties properties;
  private final RandomGenerator seeds;

  public RerunLab(
      GitCheckout checkout,
      MavenTestRunner runner,
      RerunStore store,
      LabProperties properties,
      RandomGenerator seeds) {
    this.checkout = checkout;
    this.runner = runner;
    this.store = store;
    this.properties = properties;
    this.seeds = seeds;
  }

  /**
   * Runs the suspect on its own, again and again. Every attempt is a new Maven and JVM, so nothing
   * held in memory carries over from the one before.
   *
   * @return the experiment id
   */
  public long runIsolation(Suspect suspect) {
    return experiment(
        suspect,
        ExperimentKind.ISOLATION,
        properties.isolationRuns(),
        workspace -> Attempt.isolated(runner.run(workspace, suspect.test())));
  }

  /**
   * Runs the suspect's whole class, each time in a new random order with a recorded seed.
   *
   * @return the experiment id
   */
  public long runShuffledOrder(Suspect suspect) {
    return experiment(
        suspect,
        ExperimentKind.SHUFFLED_ORDER,
        properties.shuffledRuns(),
        workspace -> runner.runShuffled(workspace, suspect.test(), seeds.nextLong()));
  }

  // Records each attempt as it finishes. Stops early once the time limit has passed, but always
  // makes at least one attempt.
  private long experiment(
      Suspect suspect, ExperimentKind kind, int runs, Function<Workspace, Attempt> runOnce) {
    long experimentId = store.startExperiment(suspect, kind);
    try (Workspace workspace = checkout.checkout(suspect.repoUrl(), suspect.commitSha())) {
      Instant deadline = Instant.now().plus(properties.experimentTimeLimit());
      for (int attempt = 1; attempt <= runs; attempt++) {
        if (attempt > 1 && Instant.now().isAfter(deadline)) {
          break;
        }
        store.recordAttempt(experimentId, attempt, runOnce.apply(workspace));
      }
    } catch (RuntimeException e) {
      store.finishExperiment(experimentId, e.getMessage());
      throw e;
    }
    store.finishExperiment(experimentId, null);
    return experimentId;
  }
}
