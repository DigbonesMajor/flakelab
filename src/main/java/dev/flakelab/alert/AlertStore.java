package dev.flakelab.alert;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AlertStore {

  // Runs in the analyzer's transaction, so the suspect just found is already counted. A repo's
  // runs are analyzed one at a time, so two of these don't race for the same test.
  private static final String RAISE_IF_OVER_THRESHOLD =
      """
      insert into alerts (repo, class_name, test_name, recent_flaky_commits)
      select :repo, :className, :testName, count(*)
      from suspects
      where repo = :repo and class_name = :className and test_name = :testName
        and found_at > now() - make_interval(secs => :windowSeconds)
      having count(*) >= :flakyCommits
         and not exists (
             select 1 from alerts
             where repo = :repo and class_name = :className and test_name = :testName
               and raised_at > now() - make_interval(secs => :windowSeconds))
      returning id
      """;

  private static final String LOCK_UNSENT =
      """
      select a.id, a.repo, a.class_name, a.test_name, a.recent_flaky_commits, f.latest_verdict
      from alerts a
      left join test_flakiness f
        on f.repo = a.repo and f.class_name = a.class_name and f.test_name = a.test_name
      where a.sent_at is null and a.attempts < :maxAttempts and a.next_attempt_at <= now()
      order by a.id
      limit :limit
      for update of a skip locked
      """;

  private static final String RETRY_LATER =
      """
      update alerts
      set attempts = attempts + 1,
          last_error = :error,
          next_attempt_at = now() + make_interval(secs => :retryDelayMillis / 1000.0 * 2 ^ attempts)
      where id = :id
      """;

  private final JdbcClient jdbc;
  private final AlertProperties properties;

  public AlertStore(JdbcClient jdbc, AlertProperties properties) {
    this.jdbc = jdbc;
    this.properties = properties;
  }

  /** For a test that was just found flaky on another commit. Returns whether it raised one. */
  public boolean raiseIfOverThreshold(String repo, String className, String testName) {
    return jdbc.sql(RAISE_IF_OVER_THRESHOLD)
        .param("repo", repo)
        .param("className", className)
        .param("testName", testName)
        .param("flakyCommits", properties.flakyCommits())
        .param("windowSeconds", properties.window().toSeconds())
        .query(Long.class)
        .optional()
        .isPresent();
  }

  List<Alert> lockUnsent(int limit) {
    return jdbc.sql(LOCK_UNSENT)
        .param("limit", limit)
        .param("maxAttempts", properties.maxAttempts())
        .query(Alert.class)
        .list();
  }

  void markSent(long id) {
    jdbc.sql("update alerts set sent_at = now(), attempts = attempts + 1 where id = :id")
        .param("id", id)
        .update();
  }

  /** The wait before the next try doubles each time, so a long outage isn't hammered. */
  void markFailed(long id, String error) {
    jdbc.sql(RETRY_LATER)
        .param("id", id)
        .param("error", error)
        .param("retryDelayMillis", properties.retryDelay().toMillis())
        .update();
  }
}
