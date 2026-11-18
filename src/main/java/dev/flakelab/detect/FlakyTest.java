package dev.flakelab.detect;

/** A test that both passed and failed on the same commit. */
public record FlakyTest(String className, String testName, String commitSha) {}
