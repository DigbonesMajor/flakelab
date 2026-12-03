package dev.flakelab.flakiness;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class FlakinessStore {

  private static final String FIND =
      """
      select repo, class_name, test_name, flaky_commits, first_flaky_at, last_flaky_at,
             last_flaky_commit, latest_verdict
      from test_flakiness
      where repo = :repo and class_name = :className and test_name = :testName
      """;

  private final JdbcClient jdbc;

  FlakinessStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  Optional<TestFlakiness> find(String repo, String className, String testName) {
    return jdbc.sql(FIND)
        .param("repo", repo)
        .param("className", className)
        .param("testName", testName)
        .query(TestFlakiness.class)
        .optional();
  }
}
