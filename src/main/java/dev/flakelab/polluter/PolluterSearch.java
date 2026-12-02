package dev.flakelab.polluter;

import java.util.List;
import java.util.function.Predicate;

/**
 * Finds the one test that breaks the victim by bisecting the tests that ran before it in a failing
 * order. Each probe runs a subset of those tests, keeping their relative order, then the victim.
 * With a single polluter among n candidates that takes at most 1 + 2·log2(n) runs.
 *
 * <p>Knows nothing about Maven: the probe is passed in, so the algorithm is tested on its own.
 */
public class PolluterSearch {

  private final int maxRuns;

  public PolluterSearch(int maxRuns) {
    if (maxRuns < 1) {
      throw new IllegalArgumentException("maxRuns must be at least 1");
    }
    this.maxRuns = maxRuns;
  }

  /**
   * @param candidates tests that ran before the victim, in the order they ran
   * @param victimFailsAfter runs the given tests in order, then the victim; true if the victim
   *     fails
   */
  public SearchResult find(List<String> candidates, Predicate<List<String>> victimFailsAfter) {
    Probe probe = new Probe(victimFailsAfter);

    // the order failed before, but it was a flaky test: make sure it still fails
    if (candidates.isEmpty() || !probe.fails(candidates)) {
      return new SearchResult.NotReplayed(probe.runs);
    }

    List<String> failing = candidates;
    while (failing.size() > 1) {
      List<String> left = failing.subList(0, failing.size() / 2);
      List<String> right = failing.subList(failing.size() / 2, failing.size());

      if (!probe.hasRunsLeft()) {
        return new SearchResult.OutOfBudget(List.copyOf(failing), probe.runs);
      }
      if (probe.fails(left)) {
        failing = left;
        continue;
      }
      if (!probe.hasRunsLeft()) {
        return new SearchResult.OutOfBudget(List.copyOf(failing), probe.runs);
      }
      if (probe.fails(right)) {
        failing = right;
        continue;
      }
      // neither half breaks the victim alone, so it takes tests from both
      return new SearchResult.NoSinglePolluter(List.copyOf(failing), probe.runs);
    }
    return new SearchResult.Found(failing.getFirst(), probe.runs);
  }

  private final class Probe {

    private final Predicate<List<String>> victimFailsAfter;
    private int runs;

    Probe(Predicate<List<String>> victimFailsAfter) {
      this.victimFailsAfter = victimFailsAfter;
    }

    boolean hasRunsLeft() {
      return runs < maxRuns;
    }

    boolean fails(List<String> before) {
      runs++;
      return victimFailsAfter.test(List.copyOf(before));
    }
  }
}
