package dev.flakelab.lab;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("flakelab.lab")
public record LabProperties(
    Path workspaceRoot,
    Duration gitTimeout,
    Duration testTimeout,
    int isolationRuns,
    int shuffledRuns,
    int polluterSearchRuns,
    int parallelRuns,
    int parallelThreads,
    Duration experimentTimeLimit) {

  /**
   * The longest a whole investigation can take: every experiment checks out the commit, runs until
   * its time limit, then lets the attempt in progress finish.
   */
  public Duration investigationTimeLimit() {
    return gitTimeout
        .plus(experimentTimeLimit)
        .plus(testTimeout)
        .multipliedBy(ExperimentKind.values().length);
  }
}
