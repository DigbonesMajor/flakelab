package dev.flakelab.detect;

import dev.flakelab.alert.AlertStore;
import dev.flakelab.events.EventPublisher;
import dev.flakelab.flakiness.FlakinessChanged;
import dev.flakelab.ingest.RunReceived;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns every new run into suspects: the tests that are now flaky on its commit. Raises an alert
 * for any that has now been flaky too often.
 */
@Component
class Analyzer {

  private final SuspectStore suspects;
  private final AlertStore alerts;
  private final EventPublisher events;
  private final ApplicationEventPublisher changes;

  Analyzer(
      SuspectStore suspects,
      AlertStore alerts,
      EventPublisher events,
      ApplicationEventPublisher changes) {
    this.suspects = suspects;
    this.alerts = alerts;
    this.events = events;
    this.changes = changes;
  }

  // The events are sent before the insert commits. If a send fails, the insert rolls back and the
  // run is retried; if the commit fails after the sends, the run is retried and the rerun lab sees
  // the suspect twice, which it already allows for.
  @KafkaListener(
      id = "analyzer",
      topics = RunReceived.TOPIC,
      groupId = "flakelab-analyzer",
      autoStartup = "${flakelab.analyzer.enabled}")
  @Transactional
  public void analyze(RunReceived run) {
    List<SuspectFound> found = suspects.addNewSuspects(run.runId(), run.repo(), run.commitSha());
    for (SuspectFound suspect : found) {
      alerts.raiseIfOverThreshold(suspect.repo(), suspect.className(), suspect.testName());
      changes.publishEvent(
          new FlakinessChanged(suspect.repo(), suspect.className(), suspect.testName()));
    }
    CompletableFuture.allOf(
            found.stream()
                .map(suspect -> events.publish(SuspectFound.TOPIC, suspect.key(), suspect))
                .toArray(CompletableFuture[]::new))
        .join();
  }
}
