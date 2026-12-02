package dev.flakelab.verdict;

import dev.flakelab.lab.Attempt;
import dev.flakelab.lab.RerunLab;
import dev.flakelab.lab.RerunStore;
import dev.flakelab.lab.Suspect;
import dev.flakelab.polluter.SearchResult;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Runs the lab's experiments on a suspect (alone, shuffled, then in parallel), classifies what it
 * saw, looks for the polluter when the test is order-dependent, and stores the verdict.
 */
@Service
public class Investigator {

  private final RerunLab lab;
  private final RerunStore attempts;
  private final RootCauseClassifier classifier;
  private final VerdictStore verdicts;

  public Investigator(
      RerunLab lab, RerunStore attempts, RootCauseClassifier classifier, VerdictStore verdicts) {
    this.lab = lab;
    this.attempts = attempts;
    this.classifier = classifier;
    this.verdicts = verdicts;
  }

  public Verdict investigate(Suspect suspect) {
    String victim = suspect.test().methodName();
    long isolationId = lab.runIsolation(suspect);
    List<Attempt> isolated = attempts.attempts(isolationId);

    // Each experiment only runs if the ones before it saw no failure: a failure alone already rules
    // out order, and a failure in some order already explains a failure in parallel.
    Long shuffledId = null;
    List<Attempt> shuffled = List.of();
    if (noneFailed(isolated)) {
      shuffledId = lab.runShuffledOrder(suspect);
      shuffled = attempts.attempts(shuffledId);
    }

    Long parallelId = null;
    List<Attempt> parallel = List.of();
    if (shuffledId != null && noneFailed(shuffled)) {
      parallelId = lab.runParallel(suspect);
      parallel = attempts.attempts(parallelId);
    }

    Verdict verdict = classifier.classify(new Evidence(victim, isolated, shuffled, parallel));

    Long searchId = null;
    if (verdict instanceof Verdict.OrderDependent order) {
      RerunLab.Experiment<SearchResult> search =
          lab.searchForPolluter(suspect, searchCandidates(order, shuffled, victim));
      searchId = search.id();
      verdict =
          switch (search.result()) {
            case SearchResult.Found found -> order.withPolluter(found.polluter());
            case SearchResult.NoSinglePolluter none -> order.narrowedTo(none.failingTogether());
            case SearchResult.OutOfBudget partial -> order.narrowedTo(partial.narrowedTo());
            case SearchResult.NotReplayed notReplayed -> order;
          };
    }

    verdicts.save(
        suspect, verdict, new ExperimentIds(isolationId, shuffledId, searchId, parallelId));
    return verdict;
  }

  private static boolean noneFailed(List<Attempt> attempts) {
    return attempts.stream().noneMatch(Attempt::failed);
  }

  // No test ran before the victim in every failing order, so no single test explains them all.
  // Search one failing order instead: that still finds the polluter for that order.
  private static List<String> searchCandidates(
      Verdict.OrderDependent order, List<Attempt> shuffled, String victim) {
    if (!order.candidatePolluters().isEmpty()) {
      return order.candidatePolluters();
    }
    return shuffled.stream()
        .filter(Attempt::failed)
        .map(attempt -> attempt.ranBefore(victim))
        .filter(before -> !before.isEmpty())
        .findFirst()
        .orElse(List.of());
  }
}
