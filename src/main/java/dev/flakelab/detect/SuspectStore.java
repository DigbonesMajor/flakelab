package dev.flakelab.detect;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SuspectStore {

  // The unique key makes this safe to repeat: a test already suspected on the commit isn't
  // returned.
  private static final String ADD_NEW_SUSPECTS =
      """
      insert into suspects (repo, commit_sha, class_name, test_name, found_in_run_id)
      select repo, commit_sha, class_name, test_name, :runId
      from flaky_tests
      where repo = :repo and commit_sha = :commitSha
      on conflict (repo, commit_sha, class_name, test_name) do nothing
      returning id as suspect_id, repo, commit_sha, class_name, test_name
      """;

  private final JdbcClient jdbc;

  public SuspectStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Records the tests that are flaky on the run's commit and weren't suspects there before. */
  public List<SuspectFound> addNewSuspects(long runId, String repo, String commitSha) {
    return jdbc.sql(ADD_NEW_SUSPECTS)
        .param("runId", runId)
        .param("repo", repo)
        .param("commitSha", commitSha)
        .query(SuspectFound.class)
        .list();
  }

  public boolean isInvestigated(long suspectId) {
    return jdbc.sql("select investigated_at is not null from suspects where id = :id")
        .param("id", suspectId)
        .query(Boolean.class)
        .optional()
        .orElse(false);
  }

  public void markInvestigated(long suspectId) {
    jdbc.sql("update suspects set investigated_at = now() where id = :id")
        .param("id", suspectId)
        .update();
  }
}
