package dev.flakelab.verdict;

import dev.flakelab.lab.Suspect;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class VerdictStore {

  private static final String INSERT_VERDICT =
      """
      with saved as (
          insert into verdicts (repo, commit_sha, class_name, test_name, kind,
                                failed_attempts, attempts, failing_seeds, candidate_polluters,
                                reason, polluter, isolation_experiment_id, shuffled_experiment_id,
                                polluter_search_experiment_id, parallel_experiment_id)
          values (:repo, :commitSha, :className, :testName, :kind,
                  :failedAttempts, :attempts, :failingSeeds, :candidatePolluters,
                  :reason, :polluter, :isolationExperimentId, :shuffledExperimentId,
                  :polluterSearchExperimentId, :parallelExperimentId)
          returning id, repo, class_name, test_name, kind
      ), rollup as (
          update test_flakiness f
          set latest_verdict = saved.kind
          from saved
          where f.repo = saved.repo
            and f.class_name = saved.class_name
            and f.test_name = saved.test_name
      )
      select id from saved
      """;

  private static final String SELECT_LATEST =
      """
      select kind, failed_attempts, attempts, failing_seeds, candidate_polluters, polluter, reason
      from verdicts
      where repo = :repo and class_name = :className and test_name = :testName
      order by decided_at desc, id desc
      limit 1
      """;

  private final JdbcClient jdbc;

  public VerdictStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public long save(Suspect suspect, Verdict verdict, ExperimentIds experiments) {
    List<Long> seeds = List.of();
    List<String> candidates = List.of();
    String polluter = null;
    String reason = null;
    switch (verdict) {
      case Verdict.OrderDependent order -> {
        seeds = order.failingSeeds();
        candidates = order.candidatePolluters();
        polluter = order.polluter().orElse(null);
      }
      case Verdict.Inconclusive inconclusive -> reason = inconclusive.reason();
      case Verdict.Timing timing -> {}
      case Verdict.Concurrency concurrency -> {}
      case Verdict.NotReproduced notReproduced -> {}
    }

    return jdbc.sql(INSERT_VERDICT)
        .param("repo", suspect.repo())
        .param("commitSha", suspect.commitSha())
        .param("className", suspect.test().className())
        .param("testName", suspect.test().methodName())
        .param("kind", kindOf(verdict))
        .param("failedAttempts", verdict.failedAttempts())
        .param("attempts", verdict.attempts())
        .param("failingSeeds", seeds.toArray(Long[]::new))
        .param("candidatePolluters", candidates.toArray(String[]::new))
        .param("polluter", polluter)
        .param("reason", reason)
        .param("isolationExperimentId", experiments.isolation())
        .param("shuffledExperimentId", experiments.shuffled(), Types.BIGINT)
        .param("polluterSearchExperimentId", experiments.polluterSearch(), Types.BIGINT)
        .param("parallelExperimentId", experiments.parallel(), Types.BIGINT)
        .query(Long.class)
        .single();
  }

  public Optional<Verdict> latest(String repo, String className, String testName) {
    return jdbc.sql(SELECT_LATEST)
        .param("repo", repo)
        .param("className", className)
        .param("testName", testName)
        .query((rs, row) -> verdict(rs))
        .optional();
  }

  private static String kindOf(Verdict verdict) {
    return switch (verdict) {
      case Verdict.Timing timing -> "TIMING";
      case Verdict.OrderDependent order -> "ORDER_DEPENDENT";
      case Verdict.Concurrency concurrency -> "CONCURRENCY";
      case Verdict.NotReproduced notReproduced -> "NOT_REPRODUCED";
      case Verdict.Inconclusive inconclusive -> "INCONCLUSIVE";
    };
  }

  private static Verdict verdict(ResultSet rs) throws SQLException {
    int failed = rs.getInt("failed_attempts");
    int attempts = rs.getInt("attempts");
    return switch (rs.getString("kind")) {
      case "TIMING" -> new Verdict.Timing(failed, attempts);
      case "ORDER_DEPENDENT" ->
          new Verdict.OrderDependent(
              failed,
              attempts,
              List.of((Long[]) rs.getArray("failing_seeds").getArray()),
              List.of((String[]) rs.getArray("candidate_polluters").getArray()),
              Optional.ofNullable(rs.getString("polluter")));
      case "CONCURRENCY" -> new Verdict.Concurrency(failed, attempts);
      case "NOT_REPRODUCED" -> new Verdict.NotReproduced(attempts);
      case "INCONCLUSIVE" -> new Verdict.Inconclusive(failed, attempts, rs.getString("reason"));
      default -> throw new IllegalStateException("Unknown verdict kind " + rs.getString("kind"));
    };
  }
}
