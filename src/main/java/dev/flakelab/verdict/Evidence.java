package dev.flakelab.verdict;

import dev.flakelab.lab.Attempt;
import java.util.List;

/**
 * Everything the lab observed about one suspect. Shuffled and parallel are empty if those runs were
 * skipped.
 */
public record Evidence(
    String suspect, List<Attempt> isolated, List<Attempt> shuffled, List<Attempt> parallel) {

  public Evidence {
    isolated = List.copyOf(isolated);
    shuffled = List.copyOf(shuffled);
    parallel = List.copyOf(parallel);
  }

  static long failures(List<Attempt> attempts) {
    return attempts.stream().filter(Attempt::failed).count();
  }

  int attempts() {
    return isolated.size() + shuffled.size() + parallel.size();
  }

  int failedAttempts() {
    return (int) (failures(isolated) + failures(shuffled) + failures(parallel));
  }
}
