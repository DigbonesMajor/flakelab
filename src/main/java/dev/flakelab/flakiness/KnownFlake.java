package dev.flakelab.flakiness;

import java.time.Instant;

/**
 * The answer CI gets for a failing test. {@code known} is true when the test was flaky on some
 * commit recently enough to still count; the other fields are there either way if it ever was.
 */
public record KnownFlake(
    boolean known,
    int flakyCommits,
    Instant lastFlakyAt,
    String lastFlakyCommit,
    String latestVerdict) {

  static final KnownFlake NEVER_FLAKY = new KnownFlake(false, 0, null, null, null);

  static KnownFlake of(TestFlakiness flakiness, Instant forgottenBefore) {
    return new KnownFlake(
        flakiness.lastFlakyAt().isAfter(forgottenBefore),
        flakiness.flakyCommits(),
        flakiness.lastFlakyAt(),
        flakiness.lastFlakyCommit(),
        flakiness.latestVerdict());
  }
}
