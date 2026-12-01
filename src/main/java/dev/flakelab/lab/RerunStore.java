package dev.flakelab.lab;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RerunStore {

  private static final String INSERT_EXPERIMENT =
      """
      insert into rerun_experiments (repo, commit_sha, class_name, test_name, kind)
      values (:repo, :commitSha, :className, :testName, :kind)
      returning id
      """;

  private static final String INSERT_ATTEMPT =
      """
      insert into rerun_attempts
          (experiment_id, attempt, status, duration_ms, failure_message, seed, test_order)
      values (:experimentId, :attempt, :status, :durationMs, :failureMessage, :seed, :testOrder)
      """;

  private static final String FINISH_EXPERIMENT =
      """
      update rerun_experiments set finished_at = now(), error = :error where id = :id
      """;

  private static final String SELECT_ATTEMPTS =
      """
      select status, duration_ms, failure_message, seed, test_order
      from rerun_attempts
      where experiment_id = :experimentId
      order by attempt
      """;

  private final JdbcClient jdbc;

  public RerunStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public long startExperiment(Suspect suspect, ExperimentKind kind) {
    return jdbc.sql(INSERT_EXPERIMENT)
        .param("repo", suspect.repo())
        .param("commitSha", suspect.commitSha())
        .param("className", suspect.test().className())
        .param("testName", suspect.test().methodName())
        .param("kind", kind.name())
        .query(Long.class)
        .single();
  }

  public void recordAttempt(long experimentId, int attempt, Attempt result) {
    TestOutcome outcome = result.outcome();
    jdbc.sql(INSERT_ATTEMPT)
        .param("experimentId", experimentId)
        .param("attempt", attempt)
        .param("status", outcome.status().name())
        .param("durationMs", outcome.duration().toMillis())
        .param("failureMessage", outcome.failureMessage())
        .param("seed", result.seed(), Types.BIGINT)
        .param("testOrder", result.testOrder().toArray(String[]::new))
        .update();
  }

  public void finishExperiment(long experimentId, String error) {
    jdbc.sql(FINISH_EXPERIMENT).param("id", experimentId).param("error", error).update();
  }

  public List<Attempt> attempts(long experimentId) {
    return jdbc.sql(SELECT_ATTEMPTS)
        .param("experimentId", experimentId)
        .query((rs, row) -> attempt(rs))
        .list();
  }

  private static Attempt attempt(ResultSet rs) throws SQLException {
    TestOutcome outcome =
        new TestOutcome(
            TestOutcome.Status.valueOf(rs.getString("status")),
            Duration.ofMillis(rs.getLong("duration_ms")),
            rs.getString("failure_message"));
    Long seed = rs.getObject("seed", Long.class);
    List<String> order = List.of((String[]) rs.getArray("test_order").getArray());
    return new Attempt(outcome, seed, order);
  }
}
