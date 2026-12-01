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
    // TODO: insert with ON CONFLICT (ci_run_id) DO NOTHING so a resent upload is ignored
    throw new UnsupportedOperationException("Run storage needs the schema first");
  }
}
