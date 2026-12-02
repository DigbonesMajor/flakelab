package dev.flakelab.verdict;

import java.util.List;

/**
 * Asks each rule in turn and takes the first answer, so the order of the rules is part of the
 * logic: timing is checked before order, because a test that fails alone would also fail in some
 * shuffled orders, and order before concurrency, because tests running in parallel also run in an
 * order nobody chose.
 */
public class RootCauseClassifier {

  private final List<VerdictRule> rules;

  public RootCauseClassifier(List<VerdictRule> rules) {
    this.rules = List.copyOf(rules);
  }

  public Verdict classify(Evidence evidence) {
    return rules.stream()
        .flatMap(rule -> rule.decide(evidence).stream())
        .findFirst()
        .orElseGet(() ->
            new Verdict.Inconclusive(
                evidence.failedAttempts(),
                evidence.attempts(),
                "Failed, but not in a way any rule explains"));
  }
}
