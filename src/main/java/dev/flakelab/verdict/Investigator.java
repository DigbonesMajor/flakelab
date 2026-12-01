package dev.flakelab.verdict;

import dev.flakelab.lab.Attempt;
import dev.flakelab.lab.RerunLab;
import dev.flakelab.lab.RerunStore;
import dev.flakelab.lab.Suspect;
import java.util.List;
import org.springframework.stereotype.Service;

/** Runs the lab's experiments on a suspect, classifies what it saw, and stores the verdict. */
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
    long isolationId = lab.runIsolation(suspect);
    List<Attempt> isolated = attempts.attempts(isolationId);

    // A failure alone already rules out order, so the shuffled runs would be wasted budget.
    Long shuffledId = null;
    List<Attempt> shuffled = List.of();
    if (isolated.stream().noneMatch(Attempt::failed)) {
      shuffledId = lab.runShuffledOrder(suspect);
      shuffled = attempts.attempts(shuffledId);
    }

    Verdict verdict =
        classifier.classify(new Evidence(suspect.test().methodName(), isolated, shuffled));
    verdicts.save(suspect, verdict, isolationId, shuffledId);
    return verdict;
  }
}
