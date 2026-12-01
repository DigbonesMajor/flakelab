package dev.flakelab.verdict;

import dev.flakelab.lab.Attempt;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Passes alone, and passes in some orders of its class but fails in others: something that runs
 * before it leaves state behind. Failing in every order isn't enough, since that also fits a test
 * that breaks whenever its class runs, whatever the order.
 */
public class FailsOnlyInSomeOrders implements VerdictRule {

  @Override
  public Optional<Verdict> decide(Evidence evidence) {
    List<Attempt> failing = evidence.shuffled().stream().filter(Attempt::failed).toList();
    boolean passedInSomeOrder = failing.size() < evidence.shuffled().size();
    if (Evidence.failures(evidence.isolated()) > 0 || failing.isEmpty() || !passedInSomeOrder) {
      return Optional.empty();
    }

    List<Long> seeds = failing.stream().map(Attempt::seed).toList();
    return Optional.of(
        new Verdict.OrderDependent(
            evidence.failedAttempts(),
            evidence.attempts(),
            seeds,
            ranBeforeEveryFailure(evidence.suspect(), failing)));
  }

  // A timed-out attempt has no recorded order, so it can't narrow anything down.
  private static List<String> ranBeforeEveryFailure(String suspect, List<Attempt> failing) {
    Set<String> candidates = null;
    for (Attempt attempt : failing) {
      if (attempt.testOrder().isEmpty()) {
        continue;
      }
      List<String> before = attempt.ranBefore(suspect);
      if (candidates == null) {
        candidates = new LinkedHashSet<>(before);
      } else {
        candidates.retainAll(before);
      }
    }
    return candidates == null ? List.of() : List.copyOf(candidates);
  }
}
