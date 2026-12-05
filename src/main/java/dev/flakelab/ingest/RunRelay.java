package dev.flakelab.ingest;

import dev.flakelab.events.EventPublisher;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes a RunReceived for every stored run. The upload only writes to Postgres, so it never
 * waits on Kafka and keeps working while Kafka is down; runs queue up in the table until this
 * catches up.
 */
@Component
@ConditionalOnBooleanProperty("flakelab.ingest.relay-enabled")
class RunRelay {

  // skip locked lets a second instance take the next batch instead of waiting for this one
  private static final String LOCK_UNPUBLISHED =
      """
      select id as run_id, repo, commit_sha, ci_run_id, received_at
      from runs
      where published_at is null
      order by id
      limit :limit
      for update skip locked
      """;

  private static final String MARK_PUBLISHED =
      "update runs set published_at = now() where id in (:ids)";

  private static final int BATCH_SIZE = 200;

  private final JdbcClient jdbc;
  private final EventPublisher events;
  private final TransactionTemplate transactions;

  RunRelay(JdbcClient jdbc, EventPublisher events, TransactionTemplate transactions) {
    this.jdbc = jdbc;
    this.events = events;
    this.transactions = transactions;
  }

  @Scheduled(fixedDelayString = "${flakelab.ingest.publish-interval}")
  void publishNewRuns() {
    int published;
    do {
      published = transactions.execute(tx -> publishBatch());
    } while (published == BATCH_SIZE);
  }

  // A crash between the send and the update publishes the batch again on the next pass, so
  // consumers see each run at least once.
  private int publishBatch() {
    List<RunReceived> runs =
        jdbc.sql(LOCK_UNPUBLISHED).param("limit", BATCH_SIZE).query(RunReceived.class).list();
    if (runs.isEmpty()) {
      return 0;
    }

    CompletableFuture.allOf(
            runs.stream()
                .map(run -> events.publish(RunReceived.TOPIC, run.repo(), run))
                .toArray(CompletableFuture[]::new))
        .join();

    jdbc.sql(MARK_PUBLISHED).param("ids", runs.stream().map(RunReceived::runId).toList()).update();
    return runs.size();
  }
}
