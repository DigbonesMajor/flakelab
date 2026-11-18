package dev.flakelab.detect;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class FlakyTestQuery {

  private final JdbcClient jdbc;

  public FlakyTestQuery(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<FlakyTest> findFlakyTests(String repo) {
    // TODO(sourabh): the "passed and failed on the same commit" query, once the schema is in.
    throw new UnsupportedOperationException("Flaky test query needs the schema first");
  }
}
