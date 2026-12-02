package dev.flakelab.verdict;

import java.util.Optional;

/**
 * Passes alone and in every order its class ran in one at a time, but fails when the class runs on
 * several threads at once: it shares something with another test that isn't thread-safe. Without
 * any sequential runs to compare against, a parallel failure could just as well be order, so this
 * rule needs them.
 */
public class FailsOnlyInParallel implements VerdictRule {

  @Override
  public Optional<Verdict> decide(Evidence evidence) {
    boolean passedOneAtATime =
        !evidence.shuffled().isEmpty()
            && Evidence.failures(evidence.isolated()) == 0
            && Evidence.failures(evidence.shuffled()) == 0;
    if (!passedOneAtATime || Evidence.failures(evidence.parallel()) == 0) {
      return Optional.empty();
    }
    return Optional.of(new Verdict.Concurrency(evidence.failedAttempts(), evidence.attempts()));
  }
}
