package dev.flakelab.alert;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * A test raises an alert when it has been flaky on {@code flakyCommits} commits within {@code
 * window}, and then not again for a {@code window}. A failed send is tried again after {@code
 * retryDelay}, then twice that, and so on, up to {@code maxAttempts} tries.
 */
@ConfigurationProperties("flakelab.alerts")
public record AlertProperties(
    int flakyCommits,
    Duration window,
    int maxPerMinute,
    int maxAttempts,
    Duration retryDelay,
    Slack slack,
    Email email) {

  public record Slack(URI webhookUrl) {}

  public record Email(String from, List<String> to) {}
}
