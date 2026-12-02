package dev.example;

import static java.util.concurrent.TimeUnit.SECONDS;

import java.util.concurrent.CyclicBarrier;
import org.junit.jupiter.api.Test;

/** Both tests pass only when they run at the same time, and both fail when they don't. */
class RunsTogetherTest {

  private static final CyclicBarrier bothRunning = new CyclicBarrier(2);

  @Test
  void meetsTheOther() throws Exception {
    bothRunning.await(2, SECONDS);
  }

  @Test
  void alsoMeetsTheOther() throws Exception {
    bothRunning.await(2, SECONDS);
  }
}
