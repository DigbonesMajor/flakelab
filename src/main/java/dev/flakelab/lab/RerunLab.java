package dev.flakelab.lab;

import dev.flakelab.polluter.PolluterSearch;
import dev.flakelab.polluter.SearchResult;
import java.time.Instant;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Supplier;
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
            (workspace, log) ->
                repeat(
                    properties.isolationRuns(),
                    log,
                    () -> Attempt.isolated(runner.run(workspace, suspect.test()))))
        .id();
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
            (workspace, log) ->
                repeat(
                    properties.shuffledRuns(),
                    log,
                    () -> runner.runShuffled(workspace, suspect.test(), seeds.nextLong())))
        .id();
  }

  /**
   * Runs the suspect's whole class with all its tests at once, on more threads than usual, so tests
   * that share something that isn't thread-safe get in each other's way.
   *
   * @return the experiment id
   */
  public long runParallel(Suspect suspect) {
    return experiment(
            suspect,
            ExperimentKind.PARALLEL,
            (workspace, log) ->
                repeat(
                    properties.parallelRuns(),
                    log,
                    () ->
                        runner.runParallel(
                            workspace, suspect.test(), properties.parallelThreads())))
        .id();
  }

  /**
   * Narrows {@code candidates}, the tests that ran before the suspect in a failing order, down to
   * the one that breaks it. Every replay is recorded as an attempt.
   */
  public Experiment<SearchResult> searchForPolluter(Suspect suspect, List<String> candidates) {
    PolluterSearch search = new PolluterSearch(properties.polluterSearchRuns());
    return experiment(
        suspect,
        ExperimentKind.POLLUTER_SEARCH,
        (workspace, log) ->
            search.find(
                candidates,
                before ->
                    log.record(runner.runInOrder(workspace, suspect.test(), before)).failed()));
  }

  public record Experiment<T>(long id, T result) {}

  private static int repeat(int runs, AttemptLog log, Supplier<Attempt> runOnce) {
    int attempts = 0;
    while (attempts < runs && !log.pastDeadline()) {
      log.record(runOnce.get());
      attempts++;
    }
    return attempts;
  }

  private <T> Experiment<T> experiment(
      Suspect suspect, ExperimentKind kind, BiFunction<Workspace, AttemptLog, T> body) {
    long experimentId = store.startExperiment(suspect, kind);
    T result;
    try (Workspace workspace = checkout.checkout(suspect.repoUrl(), suspect.commitSha())) {
      AttemptLog log =
          new AttemptLog(experimentId, Instant.now().plus(properties.experimentTimeLimit()));
      result = body.apply(workspace, log);
    } catch (RuntimeException e) {
      store.finishExperiment(experimentId, e.getMessage());
      throw e;
    }
    store.finishExperiment(experimentId, null);
    return new Experiment<>(experimentId, result);
  }

  /** Stores attempts as they finish, numbered in order. */
  private final class AttemptLog {

    private final long experimentId;
    private final Instant deadline;
    private int recorded;

    AttemptLog(long experimentId, Instant deadline) {
      this.experimentId = experimentId;
      this.deadline = deadline;
    }

    Attempt record(Attempt attempt) {
      store.recordAttempt(experimentId, ++recorded, attempt);
      return attempt;
    }

    // there is always at least one attempt, however little time is left
    boolean pastDeadline() {
      return recorded > 0 && Instant.now().isAfter(deadline);
    }
  }
}
