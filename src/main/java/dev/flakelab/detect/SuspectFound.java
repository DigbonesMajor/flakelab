package dev.flakelab.detect;

/**
 * A test passed and failed on the same commit and nobody has investigated it there yet. Keyed by
 * the test, not the repo, so one repo's suspects spread over all rerun workers.
 */
public record SuspectFound(
    long suspectId, String repo, String commitSha, String className, String testName) {

  public static final String TOPIC = "flakelab.suspects";

  public String key() {
    return repo + "/" + className + "#" + testName;
  }
}
