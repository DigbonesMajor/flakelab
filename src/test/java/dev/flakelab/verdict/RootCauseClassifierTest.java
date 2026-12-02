package dev.flakelab.verdict;

import static dev.flakelab.verdict.Attempts.VICTIM;
import static dev.flakelab.verdict.Attempts.failedAfter;
import static dev.flakelab.verdict.Attempts.failedAlone;
import static dev.flakelab.verdict.Attempts.failedInParallel;
import static dev.flakelab.verdict.Attempts.passedAfter;
import static dev.flakelab.verdict.Attempts.passedAlone;
import static dev.flakelab.verdict.Attempts.passedInParallel;
import static dev.flakelab.verdict.Attempts.timedOutShuffled;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.flakelab.lab.Attempt;
import java.util.List;
import org.junit.jupiter.api.Test;

class RootCauseClassifierTest {

  private final RootCauseClassifier classifier = new VerdictConfiguration().rootCauseClassifier();

  @Test
  void failingAloneIsTiming() {
    Verdict verdict = classify(List.of(passedAlone(), failedAlone(), passedAlone()), List.of());

    assertThat(verdict).isEqualTo(new Verdict.Timing(1, 3));
  }

  @Test
  void timingWinsEvenWhenSomeOrdersAlsoFail() {
    Verdict verdict =
        classify(
            List.of(failedAlone(), passedAlone()), List.of(failedAfter(1, "a"), passedAfter(2)));

    assertThat(verdict).isInstanceOf(Verdict.Timing.class);
  }

  @Test
  void failingOnlyInSomeOrdersIsOrderDependent() {
    Verdict verdict =
        classify(
            List.of(passedAlone(), passedAlone()),
            List.of(
                failedAfter(11, "a", "polluter", "b"),
                passedAfter(12, "b"),
                failedAfter(13, "polluter", "c", "a"),
                passedAfter(14, "c", "a")));

    assertThat(verdict)
        .isEqualTo(new Verdict.OrderDependent(2, 6, List.of(11L, 13L), List.of("a", "polluter")));
  }

  @Test
  void everyFailingOrderNarrowsTheCandidates() {
    Verdict verdict =
        classify(
            List.of(passedAlone()),
            List.of(
                failedAfter(1, "a", "polluter", "b"),
                failedAfter(2, "polluter", "b"),
                failedAfter(3, "c", "polluter"),
                passedAfter(4)));

    assertThat(((Verdict.OrderDependent) verdict).candidatePolluters()).containsExactly("polluter");
  }

  @Test
  void timedOutOrderCountsAsAFailureButDoesNotNarrowTheCandidates() {
    Verdict verdict =
        classify(
            List.of(passedAlone()),
            List.of(failedAfter(1, "polluter", "a"), timedOutShuffled(2), passedAfter(3)));

    Verdict.OrderDependent order = (Verdict.OrderDependent) verdict;
    assertThat(order.failingSeeds()).containsExactly(1L, 2L);
    assertThat(order.candidatePolluters()).containsExactly("polluter", "a");
  }

  @Test
  void failingOnlyInParallelIsConcurrency() {
    Verdict verdict =
        classify(
            List.of(passedAlone(), passedAlone()),
            List.of(passedAfter(1, "a"), passedAfter(2)),
            List.of(passedInParallel(), failedInParallel(), failedInParallel()));

    assertThat(verdict).isEqualTo(new Verdict.Concurrency(2, 7));
  }

  @Test
  void orderWinsOverConcurrency() {
    Verdict verdict =
        classify(
            List.of(passedAlone()),
            List.of(failedAfter(1, "polluter"), passedAfter(2)),
            List.of(failedInParallel()));

    assertThat(verdict).isInstanceOf(Verdict.OrderDependent.class);
  }

  @Test
  void parallelFailureWithoutSequentialRunsToCompareIsNotConcurrency() {
    Verdict verdict = classify(List.of(passedAlone()), List.of(), List.of(failedInParallel()));

    assertThat(verdict).isInstanceOf(Verdict.Inconclusive.class);
  }

  @Test
  void neverFailingIsNotReproduced() {
    Verdict verdict =
        classify(
            List.of(passedAlone(), passedAlone()),
            List.of(passedAfter(1, "a"), passedAfter(2)),
            List.of(passedInParallel()));

    assertThat(verdict).isEqualTo(new Verdict.NotReproduced(5));
  }

  @Test
  void failingInEveryOrderButNeverAloneIsInconclusive() {
    Verdict verdict =
        classify(List.of(passedAlone()), List.of(failedAfter(1, "a"), failedAfter(2, "b")));

    assertThat(verdict).isInstanceOf(Verdict.Inconclusive.class);
    assertThat(verdict.failedAttempts()).isEqualTo(2);
  }

  @Test
  void higherThresholdIgnoresASingleIsolatedFailure() {
    FailsInIsolation rule = new FailsInIsolation(2);

    Evidence evidence =
        new Evidence(VICTIM, List.of(failedAlone(), passedAlone()), List.of(), List.of());

    assertThat(rule.decide(evidence)).isEmpty();
  }

  @Test
  void thresholdBelowOneIsRejected() {
    assertThatThrownBy(() -> new FailsInIsolation(0)).isInstanceOf(IllegalArgumentException.class);
  }

  private Verdict classify(List<Attempt> isolated, List<Attempt> shuffled) {
    return classify(isolated, shuffled, List.of());
  }

  private Verdict classify(List<Attempt> isolated, List<Attempt> shuffled, List<Attempt> parallel) {
    return classifier.classify(new Evidence(VICTIM, isolated, shuffled, parallel));
  }
}
