package dev.flakelab.verdict;

import java.util.Optional;

/** One way to explain a flaky test. Empty when the evidence doesn't fit this explanation. */
@FunctionalInterface
public interface VerdictRule {

  Optional<Verdict> decide(Evidence evidence);
}
