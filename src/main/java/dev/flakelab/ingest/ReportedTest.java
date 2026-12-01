package dev.flakelab.ingest;

import java.time.Duration;

/**
 * {@code firstAttempt} differs from {@code status} when Surefire's rerunFailingTestsCount retried a
 * failure and the retry passed.
 */
public record ReportedTest(
    String className,
    String name,
    TestStatus status,
    TestStatus firstAttempt,
    Duration duration,
    String failureMessage) {}
