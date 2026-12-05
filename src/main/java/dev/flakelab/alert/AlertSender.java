package dev.flakelab.alert;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends raised alerts to every configured channel. Alerts are raised in the analyzer's transaction
 * and sent from here, so a Slack outage never holds up analysis and an alert is never lost.
 */
@Component
@ConditionalOnBooleanProperty("flakelab.alerts.sender-enabled")
class AlertSender {

  private static final Logger log = LoggerFactory.getLogger(AlertSender.class);
  private static final int BATCH_SIZE = 20;

  private final AlertStore alerts;
  private final List<AlertChannel> channels;
  private final SendRateLimit rateLimit;
  private final TransactionTemplate transactions;

  AlertSender(
      AlertStore alerts,
      List<AlertChannel> channels,
      SendRateLimit rateLimit,
      TransactionTemplate transactions) {
    this.alerts = alerts;
    this.channels = channels;
    this.rateLimit = rateLimit;
    this.transactions = transactions;
  }

  // With no channel configured, alerts wait in the table until one is.
  @Scheduled(fixedDelayString = "${flakelab.alerts.send-interval}")
  void sendRaisedAlerts() {
    if (!channels.isEmpty()) {
      transactions.executeWithoutResult(tx -> sendBatch());
    }
  }

  // If one channel fails after another took the alert, the next try sends it to both again: at
  // least once, like everything else here.
  private void sendBatch() {
    for (Alert alert : alerts.lockUnsent(BATCH_SIZE)) {
      if (!rateLimit.tryAcquire()) {
        return;
      }
      try {
        for (AlertChannel channel : channels) {
          channel.send(alert);
        }
        alerts.markSent(alert.id());
      } catch (AlertNotSentException e) {
        log.warn("Alert {} not sent: {}", alert.id(), e.getMessage());
        alerts.markFailed(alert.id(), e.getMessage());
      }
    }
  }
}
