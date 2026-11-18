package dev.flakelab.ingest;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RunStore {

  private final JdbcClient jdbc;

  public RunStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public void save(RunUpload run) {
    // TODO(sourabh): write once the V1 migration exists. The plan dedupes CI retries with a
    //  unique run id and ON CONFLICT DO NOTHING, then batch-inserts the results.
    throw new UnsupportedOperationException("Run storage needs the schema first");
  }
}
