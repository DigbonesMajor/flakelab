package dev.flakelab.verdict;

import dev.flakelab.lab.Attempt;
import java.util.List;

/** Everything the lab observed about one suspect. Shuffled is empty if those runs were skipped. */
public record Evidence(String suspect, List<Attempt> isolated, List<Attempt> shuffled) {

  public Evidence {
    isolated = List.copyOf(isolated);
    shuffled = List.copyOf(shuffled);
  }

  static long failures(List<Attempt> attempts) {
    return attempts.stream().filter(Attempt::failed).count();
  }

  int attempts() {
    return isolated.size() + shuffled.size();
  }

  int failedAttempts() {
    return (int) (failures(isolated) + failures(shuffled));
  }
}
