package dev.flakelab.alert;

class AlertNotSentException extends Exception {

  AlertNotSentException(String channel, Throwable cause) {
    super(channel + ": " + cause.getMessage(), cause);
  }
}
