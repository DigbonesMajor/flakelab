package dev.flakelab.ingest;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RunStore {

  private static final String INSERT_RUN =
      """
      insert into runs (repo, commit_sha, ci_run_id)
      values (:repo, :commitSha, :ciRunId)
      on conflict (repo, ci_run_id) do nothing
      returning id
      """;

  private static final String INSERT_RESULT =
      """
      insert into test_results (run_id, class_name, test_name, status, duration_ms, failure_message)
      values (?, ?, ?, ?, ?, ?)
      """;

  private static final int BATCH_SIZE = 1000;

  private final JdbcTemplate jdbcTemplate;
  private final JdbcClient jdbc;

  public RunStore(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
    this.jdbc = JdbcClient.create(jdbcTemplate);
  }

  /** A run that was already uploaded is ignored, so CI can safely retry an upload. */
  @Transactional
  public void save(RunUpload run) {
    jdbc.sql(INSERT_RUN)
        .param("repo", run.repo())
        .param("commitSha", run.commitSha())
        .param("ciRunId", run.ciRunId())
        .query(Long.class)
        .optional()
        .ifPresent(runId -> insertResults(runId, run.tests()));
  }

  private void insertResults(long runId, List<ReportedTest> tests) {
    jdbcTemplate.batchUpdate(
        INSERT_RESULT,
        tests,
        BATCH_SIZE,
        (ps, test) -> {
          ps.setLong(1, runId);
          ps.setString(2, test.className());
          ps.setString(3, test.name());
          ps.setString(4, test.status().name());
          ps.setLong(5, test.duration().toMillis());
          ps.setString(6, test.failureMessage());
        });
  }
}
