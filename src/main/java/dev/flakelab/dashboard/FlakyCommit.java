package dev.flakelab.dashboard;

import java.time.Instant;

public record FlakyCommit(String commitSha, Instant foundAt, String verdict, String polluter) {}
