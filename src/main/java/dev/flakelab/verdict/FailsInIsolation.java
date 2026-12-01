package dev.flakelab.verdict;

import java.util.Optional;

/**
 * Isolated attempts share nothing with other tests, not even a JVM, so a failure there can only
 * come from inside the test: sleeps, timeouts, the clock, async work it doesn't wait for.
 */
public class FailsInIsolation implements VerdictRule {

  private final int minFailures;

  public FailsInIsolation(int minFailures) {
    if (minFailures < 1) {
      throw new IllegalArgumentException("minFailures must be at least 1");
    }
    this.minFailures = minFailures;
  }

  @Override
  public Optional<Verdict> decide(Evidence evidence) {
    long failures = Evidence.failures(evidence.isolated());
    if (failures < minFailures) {
      return Optional.empty();
    }
    return Optional.of(new Verdict.Timing(evidence.failedAttempts(), evidence.attempts()));
  }
}
