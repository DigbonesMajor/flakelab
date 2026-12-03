package dev.flakelab.detect;

import dev.flakelab.events.EventPublisher;
import dev.flakelab.ingest.RunReceived;
import java.util.concurrent.CompletableFuture;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Turns every new run into suspects: the tests that are now flaky on its commit. */
@Component
class Analyzer {

  private final SuspectStore suspects;
  private final EventPublisher events;

  Analyzer(SuspectStore suspects, EventPublisher events) {
    this.suspects = suspects;
    this.events = events;
  }

  // The events are sent before the insert commits. If a send fails, the insert rolls back and the
  // run is retried; if the commit fails after the sends, the run is retried and the rerun lab sees
  // the suspect twice, which it already allows for.
  @KafkaListener(id = "analyzer", topics = RunReceived.TOPIC, groupId = "flakelab-analyzer")
  @Transactional
  public void analyze(RunReceived run) {
    CompletableFuture.allOf(
            suspects.addNewSuspects(run.runId(), run.repo(), run.commitSha()).stream()
                .map(suspect -> events.publish(SuspectFound.TOPIC, suspect.key(), suspect))
                .toArray(CompletableFuture[]::new))
        .join();
  }
}
