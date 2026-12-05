package dev.flakelab.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DashboardQuery {

  private static final String REPOS = "select distinct repo from test_flakiness order by repo";

  // A commit counts as flaky on the day of the run that showed it, so a day can never have more
  // flaky commits than commits. The run already implies s.repo = :repo, but without it Postgres
  // hashes every repo's suspects instead of reading this one's from an index.
  private static final String COMMITS =
      """
      select count(distinct r.commit_sha) as commits,
             count(distinct s.commit_sha) as flaky_commits
      from runs r
      left join suspects s on s.found_in_run_id = r.id and s.repo = :repo
      where r.repo = :repo and r.received_at >= :since
      """;

  private static final String CAUSES =
      """
      select coalesce(latest_verdict, 'PENDING') as cause, count(*) as tests
      from test_flakiness
      where repo = :repo and last_flaky_at >= :since
      group by 1
      order by 2 desc, 1
      """;

  // Counts per day first and then fills in the days without builds. Joining runs to a calendar
  // instead makes Postgres compare every run with every day rather than use the index.
  private static final String TREND =
      """
      with per_day as (
          select cast(r.received_at at time zone 'UTC' as date) as day,
                 count(distinct r.commit_sha) as commits,
                 count(distinct s.commit_sha) as flaky_commits
          from runs r
          left join suspects s on s.found_in_run_id = r.id and s.repo = :repo
          where r.repo = :repo and r.received_at >= :since
          group by 1
      )
      select d.day, coalesce(p.commits, 0) as commits, coalesce(p.flaky_commits, 0) as flaky_commits
      from (select cast(:firstDay as date) + n as day from generate_series(0, :days - 1) as n) d
      left join per_day p using (day)
      order by d.day
      """;

  // Ranked by commits inside the window, not the rollup's all-time count, so a test that was fixed
  // months ago doesn't sit on top forever.
  private static final String FLAKIEST =
      """
      with recent as (
          select class_name, test_name, count(*) as recent_flaky_commits
          from suspects
          where repo = :repo and found_at >= :since
          group by class_name, test_name
      )
      select r.class_name, r.test_name, r.recent_flaky_commits, f.flaky_commits,
             f.first_flaky_at, f.last_flaky_at, f.last_flaky_commit, f.latest_verdict, v.polluter
      from recent r
      join test_flakiness f
        on f.repo = :repo and f.class_name = r.class_name and f.test_name = r.test_name
      left join lateral (
          select polluter
          from verdicts
          where repo = :repo and class_name = r.class_name and test_name = r.test_name
          order by decided_at desc, id desc
          limit 1
      ) v on true
      order by r.recent_flaky_commits desc, f.last_flaky_at desc, r.class_name, r.test_name
      limit :limit
      """;

  private static final String HISTORY =
      """
      select s.commit_sha, s.found_at, v.kind as verdict, v.polluter
      from suspects s
      left join lateral (
          select kind, polluter
          from verdicts
          where repo = s.repo and class_name = s.class_name and test_name = s.test_name
            and commit_sha = s.commit_sha
          order by decided_at desc, id desc
          limit 1
      ) v on true
      where s.repo = :repo and s.class_name = :className and s.test_name = :testName
      order by s.found_at desc, s.id desc
      limit :limit
      """;

  private record CommitCounts(int commits, int flakyCommits) {}

  private final JdbcClient jdbc;

  public DashboardQuery(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<String> repos() {
    return jdbc.sql(REPOS).query(String.class).list();
  }

  public Summary summary(String repo, Instant since) {
    CommitCounts commits =
        jdbc.sql(COMMITS)
            .param("repo", repo)
            .param("since", since.atOffset(ZoneOffset.UTC))
            .query(CommitCounts.class)
            .single();
    List<CauseCount> causes =
        jdbc.sql(CAUSES)
            .param("repo", repo)
            .param("since", since.atOffset(ZoneOffset.UTC))
            .query(CauseCount.class)
            .list();
    int flakyTests = causes.stream().mapToInt(CauseCount::tests).sum();
    return new Summary(commits.commits(), commits.flakyCommits(), flakyTests, causes);
  }

  public List<TrendDay> trend(String repo, LocalDate firstDay, int days) {
    return jdbc.sql(TREND)
        .param("repo", repo)
        .param("since", firstDay.atStartOfDay().atOffset(ZoneOffset.UTC))
        .param("firstDay", firstDay)
        .param("days", days)
        .query(TrendDay.class)
        .list();
  }

  public List<FlakiestTest> flakiest(String repo, Instant since, int limit) {
    return jdbc.sql(FLAKIEST)
        .param("repo", repo)
        .param("since", since.atOffset(ZoneOffset.UTC))
        .param("limit", limit)
        .query(FlakiestTest.class)
        .list();
  }

  public List<FlakyCommit> history(String repo, String className, String testName, int limit) {
    return jdbc.sql(HISTORY)
        .param("repo", repo)
        .param("className", className)
        .param("testName", testName)
        .param("limit", limit)
        .query(FlakyCommit.class)
        .list();
  }
}
