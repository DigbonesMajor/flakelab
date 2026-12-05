package dev.flakelab.dashboard;

import java.util.List;

public record Summary(int commits, int flakyCommits, int flakyTests, List<CauseCount> causes) {}
