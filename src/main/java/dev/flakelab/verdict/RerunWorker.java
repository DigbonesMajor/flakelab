package dev.flakelab.verdict;

import dev.flakelab.detect.SuspectFound;
import dev.flakelab.detect.SuspectStore;
import dev.flakelab.flakiness.FlakinessChanged;
import dev.flakelab.lab.LabProperties;
import dev.flakelab.lab.Suspect;
import dev.flakelab.lab.TestCase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Investigates suspects as they are found. An investigation takes minutes to hours, so a worker
 * takes one suspect per poll and Kafka is told to wait that long before it gives the suspect to
 * another worker.
 */
@Component
class RerunWorker {

  private final Investigator investigator;
  private final SuspectStore suspects;
  private final LabProperties lab;
  private final ApplicationEventPublisher changes;
  private final String repoUrlTemplate;

  RerunWorker(
      Investigator investigator,
      SuspectStore suspects,
      LabProperties lab,
      ApplicationEventPublisher changes,
      @Value("${flakelab.lab.repo-url-template}") String repoUrlTemplate) {
    this.investigator = investigator;
    this.suspects = suspects;
    this.lab = lab;
    this.changes = changes;
    this.repoUrlTemplate = repoUrlTemplate;
  }

  @KafkaListener(
      id = "rerun-lab",
      topics = SuspectFound.TOPIC,
      groupId = "flakelab-rerun-lab",
      concurrency = "${flakelab.lab.workers}",
      autoStartup = "${flakelab.lab.enabled}",
      properties = {
        "max.poll.records=1",
        "max.poll.interval.ms=#{__listener.maxPollIntervalMillis()}"
      })
  public void investigate(SuspectFound found) {
    // Delivery is at least once, so the same suspect can come back after it was investigated.
    if (suspects.isInvestigated(found.suspectId())) {
      return;
    }
    investigator.investigate(
        new Suspect(
            found.repo(),
            repoUrlTemplate.replace("{repo}", found.repo()),
            found.commitSha(),
            new TestCase(found.className(), found.testName())));
    changes.publishEvent(new FlakinessChanged(found.repo(), found.className(), found.testName()));
    suspects.markInvestigated(found.suspectId());
  }

  public long maxPollIntervalMillis() {
    return lab.investigationTimeLimit().toMillis();
  }
}
