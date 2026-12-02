package dev.flakelab.verdict;

import java.util.List;

/** A verdict flattened for JSON, with {@code kind} saying which fields apply. */
public record VerdictView(
    String kind,
    int failedAttempts,
    int attempts,
    List<Long> failingSeeds,
    List<String> candidatePolluters,
    String polluter,
    String reason) {

  static VerdictView of(Verdict verdict) {
    return switch (verdict) {
      case Verdict.Timing timing ->
          new VerdictView(
              "TIMING",
              timing.failedAttempts(),
              timing.attempts(),
              List.of(),
              List.of(),
              null,
              null);
      case Verdict.OrderDependent order ->
          new VerdictView(
              "ORDER_DEPENDENT",
              order.failedAttempts(),
              order.attempts(),
              order.failingSeeds(),
              order.candidatePolluters(),
              order.polluter().orElse(null),
              null);
      case Verdict.Concurrency concurrency ->
          new VerdictView(
              "CONCURRENCY",
              concurrency.failedAttempts(),
              concurrency.attempts(),
              List.of(),
              List.of(),
              null,
              null);
      case Verdict.NotReproduced none ->
          new VerdictView("NOT_REPRODUCED", 0, none.attempts(), List.of(), List.of(), null, null);
      case Verdict.Inconclusive inconclusive ->
          new VerdictView(
              "INCONCLUSIVE",
              inconclusive.failedAttempts(),
              inconclusive.attempts(),
              List.of(),
              List.of(),
              null,
              inconclusive.reason());
    };
  }
}
