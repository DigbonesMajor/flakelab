package dev.flakelab.detect;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class FlakyTestQuery {

  // ERROR counts as a fail since timeouts often show up that way; SKIPPED tells us nothing.
  private static final String FLAKY_TESTS =
      """
      select r.commit_sha, t.class_name, t.test_name
      from test_results t
      join runs r on r.id = t.run_id
      where r.repo = :repo
      group by r.commit_sha, t.class_name, t.test_name
      having bool_or(t.status = 'PASSED')
         and bool_or(t.status in ('FAILED', 'ERROR'))
      order by t.class_name, t.test_name, r.commit_sha
      """;

  private final JdbcClient jdbc;

  public FlakyTestQuery(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<FlakyTest> findFlakyTests(String repo) {
    return jdbc.sql(FLAKY_TESTS).param("repo", repo).query(FlakyTest.class).list();
  }
}
