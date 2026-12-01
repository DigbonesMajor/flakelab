package dev.flakelab.detect;

public record FlakyTest(String className, String testName, String commitSha) {}
