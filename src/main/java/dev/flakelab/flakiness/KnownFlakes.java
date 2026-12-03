package dev.flakelab.flakiness;

import java.time.Clock;
import org.springframework.stereotype.Service;

@Service
public class KnownFlakes {

  private final FlakinessCache cache;
  private final FlakinessStore store;
  private final KnownFlakeProperties properties;
  private final Clock clock;

  KnownFlakes(
      FlakinessCache cache, FlakinessStore store, KnownFlakeProperties properties, Clock clock) {
    this.cache = cache;
    this.store = store;
    this.properties = properties;
    this.clock = clock;
  }

  // "known" is worked out on every read, not cached, so a test stops being a known flake on time
  // however long its row sits in Redis.
  public KnownFlake lookup(String repo, String className, String testName) {
    return cache
        .find(repo, className, testName, () -> store.find(repo, className, testName))
        .map(flakiness -> KnownFlake.of(flakiness, clock.instant().minus(properties.forgetAfter())))
        .orElse(KnownFlake.NEVER_FLAKY);
  }
}
