package dev.flakelab;

import java.util.Random;
import java.util.random.RandomGenerator;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * A fixed sequence of shuffles, so whether a polluter ever runs first in a test doesn't depend on
 * luck.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FixedShuffleSeeds {

  @Bean
  @Primary
  RandomGenerator fixedShuffleSeeds() {
    return new Random(2026);
  }
}
