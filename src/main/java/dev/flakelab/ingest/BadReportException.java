package dev.flakelab.ingest;

public class BadReportException extends RuntimeException {

  public BadReportException(String message, Throwable cause) {
    super(message, cause);
  }
}
