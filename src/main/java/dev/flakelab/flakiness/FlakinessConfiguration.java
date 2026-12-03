package dev.flakelab.flakiness;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class FlakinessConfiguration {

  /** A bean, so a test can move time forward to check when a flake is forgotten. */
  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
