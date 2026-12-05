package dev.flakelab.dashboard;

/**
 * How many flaky tests have this latest verdict; {@code PENDING} when the lab hasn't decided yet.
 */
public record CauseCount(String cause, int tests) {}
