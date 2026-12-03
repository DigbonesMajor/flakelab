package dev.flakelab.ingest;

import java.time.Instant;

/**
 * A CI run's results are stored. Keyed by repo, so a repo's runs land on one partition and are
 * never analyzed at the same time.
 */
public record RunReceived(
    long runId, String repo, String commitSha, String ciRunId, Instant receivedAt) {

  public static final String TOPIC = "flakelab.runs";
}
