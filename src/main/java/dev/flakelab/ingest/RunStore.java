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
    // TODO: needs the V1 migration. Insert the run with ON CONFLICT (ci_run_id) DO NOTHING so a
    //  resent webhook is ignored, then batch-insert its results.
    throw new UnsupportedOperationException("Run storage needs the schema first");
  }
}
