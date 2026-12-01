package dev.flakelab.lab;

/** The build broke before the test could run, so there is no outcome to record. */
public class TestRunFailedException extends RuntimeException {

  public TestRunFailedException(String message) {
    super(message);
  }

  public TestRunFailedException(String message, Throwable cause) {
    super(message, cause);
  }
}
