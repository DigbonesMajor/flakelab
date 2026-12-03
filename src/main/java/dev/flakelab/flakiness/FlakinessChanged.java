package dev.flakelab.flakiness;

/** The test became flaky on another commit or got a new verdict, so its cached answer is stale. */
public record FlakinessChanged(String repo, String className, String testName) {}
