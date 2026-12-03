package dev.flakelab.alert;

/** Somewhere alerts go: a Slack channel, a mailing list. */
interface AlertChannel {

  void send(Alert alert) throws AlertNotSentException;
}
