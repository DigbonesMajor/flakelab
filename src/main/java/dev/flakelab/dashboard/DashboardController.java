package dev.flakelab.dashboard;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only views over suspects, verdicts and the flakiness rollup, for the page in {@code
 * static/}. A window of N days means today and the N - 1 days before it, in UTC, for every view, so
 * the totals and the daily trend add up to the same thing.
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

  private static final int MAX_DAYS = 90;
  private static final int MAX_ROWS = 100;

  private final DashboardQuery query;
  private final Clock clock;

  public DashboardController(DashboardQuery query, Clock clock) {
    this.query = query;
    this.clock = clock;
  }

  @GetMapping("/repos")
  public List<String> repos() {
    return query.repos();
  }

  @GetMapping("/summary")
  public Summary summary(@RequestParam String repo, @RequestParam(defaultValue = "30") int days) {
    return query.summary(repo, startOfWindow(days));
  }

  @GetMapping("/trend")
  public List<TrendDay> trend(
      @RequestParam String repo, @RequestParam(defaultValue = "30") int days) {
    return query.trend(repo, firstDayOfWindow(days), days);
  }

  @GetMapping("/flakiest")
  public List<FlakiestTest> flakiest(
      @RequestParam String repo,
      @RequestParam(defaultValue = "30") int days,
      @RequestParam(defaultValue = "20") int limit) {
    checkLimit(limit);
    return query.flakiest(repo, startOfWindow(days), limit);
  }

  @GetMapping("/history")
  public List<FlakyCommit> history(
      @RequestParam String repo,
      @RequestParam String className,
      @RequestParam String testName,
      @RequestParam(defaultValue = "50") int limit) {
    checkLimit(limit);
    return query.history(repo, className, testName, limit);
  }

  private Instant startOfWindow(int days) {
    return firstDayOfWindow(days).atStartOfDay(ZoneOffset.UTC).toInstant();
  }

  private LocalDate firstDayOfWindow(int days) {
    if (days < 1 || days > MAX_DAYS) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "days must be between 1 and " + MAX_DAYS);
    }
    return today().minusDays(days - 1);
  }

  private LocalDate today() {
    return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
  }

  private static void checkLimit(int limit) {
    if (limit < 1 || limit > MAX_ROWS) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "limit must be between 1 and " + MAX_ROWS);
    }
  }
}
