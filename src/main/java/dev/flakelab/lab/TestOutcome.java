package dev.flakelab.lab;

import java.time.Duration;

public record TestOutcome(Status status, Duration duration, String failureMessage) {

  public enum Status {
    PASSED,
    FAILED,
    ERROR,
    TIMED_OUT
  }

  static TestOutcome timedOut(Duration after) {
    return new TestOutcome(Status.TIMED_OUT, after, "No result after " + after);
  }
}
