package dev.flakelab.verdict;

import dev.flakelab.lab.Attempt;
import dev.flakelab.lab.TestOutcome;
import dev.flakelab.lab.TestOutcome.Status;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

final class Attempts {

  static final String VICTIM = "victim";

  private Attempts() {}

  static Attempt passedAlone() {
    return new Attempt(outcome(Status.PASSED), null, List.of());
  }

  static Attempt failedAlone() {
    return new Attempt(outcome(Status.FAILED), null, List.of());
  }

  static Attempt passedInParallel() {
    return new Attempt(outcome(Status.PASSED), null, List.of());
  }

  static Attempt failedInParallel() {
    return new Attempt(outcome(Status.FAILED), null, List.of());
  }

  static Attempt passedAfter(long seed, String... ranBefore) {
    return shuffled(Status.PASSED, seed, ranBefore);
  }

  static Attempt failedAfter(long seed, String... ranBefore) {
    return shuffled(Status.FAILED, seed, ranBefore);
  }

  static Attempt timedOutShuffled(long seed) {
    return new Attempt(outcome(Status.TIMED_OUT), seed, List.of());
  }

  private static Attempt shuffled(Status status, long seed, String... ranBefore) {
    List<String> order = Stream.concat(List.of(ranBefore).stream(), Stream.of(VICTIM)).toList();
    return new Attempt(outcome(status), seed, order);
  }

  private static TestOutcome outcome(Status status) {
    return new TestOutcome(
        status, Duration.ofMillis(10), status == Status.PASSED ? null : "assertion failed");
  }
}
