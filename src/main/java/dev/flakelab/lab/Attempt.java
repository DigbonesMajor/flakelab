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
}
