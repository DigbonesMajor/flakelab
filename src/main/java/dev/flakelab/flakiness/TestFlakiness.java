package dev.flakelab.flakiness;

import java.time.Instant;

/** A test's row in the flakiness rollup: how often it has been flaky, and what the lab said. */
public record TestFlakiness(
    String repo,
    String className,
    String testName,
    int flakyCommits,
    Instant firstFlakyAt,
    Instant lastFlakyAt,
    String lastFlakyCommit,
    String latestVerdict) {}
