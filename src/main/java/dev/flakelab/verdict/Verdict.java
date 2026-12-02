package dev.flakelab.verdict;

import java.util.List;
import java.util.Optional;

/** Why a suspect test is flaky, with the numbers that led there. */
public sealed interface Verdict {

  int failedAttempts();

  int attempts();

  /** Failed while running alone in a fresh JVM, so no other test can be the cause. */
  record Timing(int failedAttempts, int attempts) implements Verdict {}

  /**
   * Passed alone but failed in some shuffled orders. {@code candidatePolluters} are the tests that
   * ran before the suspect in every failing order, so the polluter is one of them. Once the
   * polluter search has run, they are what it narrowed down to, and {@code polluter} is set if it
   * found one.
   */
  record OrderDependent(
      int failedAttempts,
      int attempts,
      List<Long> failingSeeds,
      List<String> candidatePolluters,
      Optional<String> polluter)
      implements Verdict {

    public OrderDependent(
        int failedAttempts,
        int attempts,
        List<Long> failingSeeds,
        List<String> candidatePolluters) {
      this(failedAttempts, attempts, failingSeeds, candidatePolluters, Optional.empty());
    }

    public OrderDependent withPolluter(String polluter) {
      return new OrderDependent(
          failedAttempts, attempts, failingSeeds, List.of(polluter), Optional.of(polluter));
    }

    public OrderDependent narrowedTo(List<String> candidates) {
      return new OrderDependent(failedAttempts, attempts, failingSeeds, candidates, polluter);
    }
  }

  /** Passed alone and in every shuffled order, but failed when its class ran in parallel. */
  record Concurrency(int failedAttempts, int attempts) implements Verdict {}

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
