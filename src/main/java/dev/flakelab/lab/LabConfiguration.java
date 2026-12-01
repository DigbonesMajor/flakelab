package dev.flakelab.lab;

import java.util.Random;
import java.util.random.RandomGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class LabConfiguration {

  /** Where shuffle seeds come from. A bean, so a test can swap in a fixed sequence. */
  @Bean
  RandomGenerator shuffleSeeds() {
    return new Random();
  }
}
