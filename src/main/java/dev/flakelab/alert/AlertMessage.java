package dev.flakelab.alert;

import java.time.Duration;

/** The words of an alert, the same in every channel. */
record AlertMessage(String subject, String body) {

  static AlertMessage of(Alert alert, Duration window) {
    String test = alert.className() + "#" + alert.testName();
    String verdict =
        alert.latestVerdict() == null
            ? "The rerun lab hasn't finished with it yet."
            : "The rerun lab's latest verdict: " + describe(alert.latestVerdict()) + ".";
    return new AlertMessage(
        "Flaky test in " + alert.repo() + ": " + test,
        "%s in %s was flaky on %d commits in the last %s. %s"
            .formatted(test, alert.repo(), alert.recentFlakyCommits(), describe(window), verdict));
  }

  private static String describe(String verdict) {
    return verdict.toLowerCase().replace('_', ' ');
  }

  private static String describe(Duration window) {
    if (window.toDays() > 1) {
      return window.toDays() + " days";
    }
    return window.toHours() > 1 ? window.toHours() + " hours" : window.toMinutes() + " minutes";
  }
}
