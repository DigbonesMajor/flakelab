package dev.flakelab.flakiness;

import dev.flakelab.redis.BestEffortRedis;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rollup rows in Redis, read through to Postgres on a miss. Tests that have never been flaky are
 * cached too, as an empty string: most lookups are for tests that failed for real, and without that
 * every one of them would reach Postgres.
 */
@Component
class FlakinessCache {

  private static final String NEVER_FLAKY = "";

  private final BestEffortRedis redis;
  private final JsonMapper json;
  private final KnownFlakeProperties properties;

  FlakinessCache(BestEffortRedis redis, JsonMapper json, KnownFlakeProperties properties) {
    this.redis = redis;
    this.json = json;
    this.properties = properties;
  }

  Optional<TestFlakiness> find(
      String repo, String className, String testName, Supplier<Optional<TestFlakiness>> load) {
    if (!properties.cacheEnabled()) {
      return load.get();
    }
    String key = key(repo, className, testName);
    Optional<String> cached = redis.call(r -> r.opsForValue().get(key));
    if (cached.isPresent()) {
      return parse(cached.get());
    }

    Optional<TestFlakiness> loaded = load.get();
    String value = loaded.map(json::writeValueAsString).orElse(NEVER_FLAKY);
    redis.call(r -> r.opsForValue().setIfAbsent(key, value, properties.cacheTtl()));
    return loaded;
  }

  // After the commit, or a reader could cache the old row again before the new one is visible.
  @TransactionalEventListener(fallbackExecution = true)
  void evict(FlakinessChanged change) {
    redis.call(r -> r.delete(key(change.repo(), change.className(), change.testName())));
  }

  private Optional<TestFlakiness> parse(String value) {
    if (value.equals(NEVER_FLAKY)) {
      return Optional.empty();
    }
    return Optional.of(json.readValue(value, TestFlakiness.class));
  }

  private static String key(String repo, String className, String testName) {
    return "flakelab:flakiness:" + repo + ":" + className + "#" + testName;
  }
}
