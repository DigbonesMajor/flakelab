package dev.flakelab.dashboard;

import java.time.LocalDate;

/** One UTC day: how many commits were built, and on how many of them some test turned out flaky. */
public record TrendDay(LocalDate day, int commits, int flakyCommits) {}
