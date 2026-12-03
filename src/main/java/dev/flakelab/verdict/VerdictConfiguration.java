package dev.flakelab.verdict;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class VerdictConfiguration {

  // One failure alone in a fresh JVM is already proof the cause is inside the test. Raise this if
  // the build machines are noisy enough to fail healthy tests now and then.
  private static final int MIN_ISOLATED_FAILURES = 1;

  @Bean
  RootCauseClassifier rootCauseClassifier() {
    return new RootCauseClassifier(
        List.of(
            new FailsInIsolation(MIN_ISOLATED_FAILURES),
            new FailsOnlyInSomeOrders(),
            new FailsOnlyInParallel(),
            new NeverFailed()));
  }
}
