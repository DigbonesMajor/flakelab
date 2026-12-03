package dev.flakelab.detect;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SuspectStore {

  // The unique key makes this safe to repeat: a test already suspected on the commit isn't
  // returned, and isn't counted again in test_flakiness.
  private static final String ADD_NEW_SUSPECTS =
      """
      with new_suspects as (
          insert into suspects (repo, commit_sha, class_name, test_name, found_in_run_id)
          select repo, commit_sha, class_name, test_name, :runId
          from flaky_tests
          where repo = :repo and commit_sha = :commitSha
          on conflict (repo, commit_sha, class_name, test_name) do nothing
          returning id, repo, commit_sha, class_name, test_name, found_at
      ), rollup as (
          insert into test_flakiness (repo, class_name, test_name, flaky_commits,
                                      first_flaky_at, last_flaky_at, last_flaky_commit)
          select repo, class_name, test_name, 1, found_at, found_at, commit_sha
          from new_suspects
          on conflict (repo, class_name, test_name) do update
          set flaky_commits = test_flakiness.flaky_commits + 1,
              last_flaky_at = excluded.last_flaky_at,
              last_flaky_commit = excluded.last_flaky_commit
      )
      select id as suspect_id, repo, commit_sha, class_name, test_name
      from new_suspects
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
