package dev.example;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

class SampleTest {

  private static boolean ranBefore;

  @Test
  void passes() {
    assertEquals(2, 1 + 1);
  }

  @Test
  void fails() {
    assertEquals(3, 1 + 1);
  }

  @Test
  void failsOnlyTheFirstTime() {
    boolean firstRun = !ranBefore;
    ranBefore = true;
    assertEquals(false, firstRun);
  }

  @Test
  void throwsException() {
    throw new IllegalStateException("boom");
  }

  @Test
  void hangs() throws InterruptedException {
    Thread.sleep(60_000);
  }

  @Test
  @Disabled
  void disabled() {}
}
