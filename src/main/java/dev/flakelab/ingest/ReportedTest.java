package dev.flakelab.ingest;

import java.time.Duration;

/** One {@code <testcase>} from a JUnit XML report, before it is stored. */
public record ReportedTest(
    String className, String name, TestStatus status, Duration duration, String failureMessage) {}
