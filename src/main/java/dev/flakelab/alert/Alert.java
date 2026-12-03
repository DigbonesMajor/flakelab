package dev.flakelab.alert;

/** An alert waiting to go out, with the test's latest verdict as of now. */
record Alert(
    long id,
    String repo,
    String className,
    String testName,
    int recentFlakyCommits,
    String latestVerdict) {}
