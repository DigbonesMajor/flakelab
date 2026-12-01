package dev.flakelab.verdict;

import java.util.List;

/** Why a suspect test is flaky, with the numbers that led there. */
public sealed interface Verdict {

  int failedAttempts();

  int attempts();

  /** Failed while running alone in a fresh JVM, so no other test can be the cause. */
  record Timing(int failedAttempts, int attempts) implements Verdict {}

  /**
   * Passed alone but failed in some shuffled orders. {@code candidatePolluters} are the tests that
   * ran before the suspect in every failing order, so the polluter is one of them.
   */
  record OrderDependent(
      int failedAttempts, int attempts, List<Long> failingSeeds, List<String> candidatePolluters)
      implements Verdict {}

  /** Passed every attempt within the budget. */
  record NotReproduced(int attempts) implements Verdict {

    @Override
    public int failedAttempts() {
      return 0;
    }
  }

  /** Failed, but not in a pattern any rule explains. */
  record Inconclusive(int failedAttempts, int attempts, String reason) implements Verdict {}
}
