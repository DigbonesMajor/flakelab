package dev.flakelab.dashboard;

import java.time.Instant;

/**
 * A row of the flakiest-tests table. {@code recentFlakyCommits} is what it is ranked by: the
 * commits it was flaky on inside the dashboard's window. The rest comes from the rollup and covers
 * all time.
 */
public record FlakiestTest(
    String className,
    String testName,
    int recentFlakyCommits,
    int flakyCommits,
    Instant firstFlakyAt,
    Instant lastFlakyAt,
    String lastFlakyCommit,
    String latestVerdict,
    String polluter) {}
