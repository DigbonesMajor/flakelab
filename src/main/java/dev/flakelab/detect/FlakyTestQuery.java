package dev.flakelab.detect;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class FlakyTestQuery {

  private static final String FLAKY_TESTS =
      """
      select commit_sha, class_name, test_name
      from flaky_tests
      where repo = :repo
      order by class_name, test_name, commit_sha
      """;

  private final JdbcClient jdbc;

  public FlakyTestQuery(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<FlakyTest> findFlakyTests(String repo) {
    return jdbc.sql(FLAKY_TESTS).param("repo", repo).query(FlakyTest.class).list();
  }
}
