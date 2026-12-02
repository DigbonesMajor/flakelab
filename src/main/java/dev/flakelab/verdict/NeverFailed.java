package dev.flakelab.verdict;

import java.util.Optional;

public class NeverFailed implements VerdictRule {

  @Override
  public Optional<Verdict> decide(Evidence evidence) {
    if (evidence.failedAttempts() > 0) {
      return Optional.empty();
    }
    return Optional.of(new Verdict.NotReproduced(evidence.attempts()));
  }
}
