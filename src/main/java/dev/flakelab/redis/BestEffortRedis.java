package dev.flakelab.redis;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Redis as something FlakeLab can do without. A failed command returns empty instead of throwing,
 * and after a failure Redis is left alone for a while, so an outage costs one timeout per {@code
 * retryAfter} instead of one per request.
 */
@Component
public class BestEffortRedis {

  private static final Logger log = LoggerFactory.getLogger(BestEffortRedis.class);

  private final StringRedisTemplate redis;
  private final Duration retryAfter;
  private volatile Instant skipUntil = Instant.MIN;

  public BestEffortRedis(
      StringRedisTemplate redis, @Value("${flakelab.redis.retry-after}") Duration retryAfter) {
    this.redis = redis;
    this.retryAfter = retryAfter;
  }

  /** Empty when the command returned null, failed, or Redis is being skipped after a failure. */
  public <T> Optional<T> call(Function<StringRedisTemplate, T> command) {
    if (Instant.now().isBefore(skipUntil)) {
      return Optional.empty();
    }
    try {
      return Optional.ofNullable(command.apply(redis));
    } catch (DataAccessException e) {
      skipUntil = Instant.now().plus(retryAfter);
      log.warn("Redis failed, going without it for {}: {}", retryAfter, e.toString());
      return Optional.empty();
    }
  }
}
