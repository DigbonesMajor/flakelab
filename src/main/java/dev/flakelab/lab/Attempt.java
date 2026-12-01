package dev.flakelab.lab;

import java.util.List;

/**
 * One run inside an experiment. For a shuffled run, {@code testOrder} lists the methods of the
 * suspect's class in the order they ran; isolated runs have no seed and an empty order.
 */
public record Attempt(TestOutcome outcome, Long seed, List<String> testOrder) {

  static Attempt isolated(TestOutcome outcome) {
    return new Attempt(outcome, null, List.of());
  }

  /** A timeout counts as a failure: a test that hangs sometimes is flaky too. */
  public boolean failed() {
    return outcome.status() != TestOutcome.Status.PASSED;
  }

  /** The tests that ran before {@code test}, in order. Empty if it isn't in the order. */
  public List<String> ranBefore(String test) {
    int position = testOrder.indexOf(test);
    return position < 0 ? List.of() : testOrder.subList(0, position);
  }
}
