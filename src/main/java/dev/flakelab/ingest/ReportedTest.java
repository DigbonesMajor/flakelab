package dev.flakelab.ingest;

import java.time.Duration;

public record ReportedTest(
    String className, String name, TestStatus status, Duration duration, String failureMessage) {}
