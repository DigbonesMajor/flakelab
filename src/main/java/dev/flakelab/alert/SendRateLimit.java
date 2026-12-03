package dev.flakelab.alert;

import dev.flakelab.redis.BestEffortRedis;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * How many alerts all instances together may send per minute, so a bad commit that makes fifty
 * tests flaky at once doesn't flood the channel or hit Slack's own limit. A counter per minute in
 * Redis, shared by every instance.
 */
@Component
class SendRateLimit {

  // INCR and EXPIRE in one step, so a crash between them can't leave a counter that never expires
  private static final RedisScript<Long> COUNT =
      RedisScript.of(
          """
          local sent = redis.call('INCR', KEYS[1])
          if sent == 1 then
            redis.call('EXPIRE', KEYS[1], ARGV[1])
          end
          return sent
          """,
          Long.class);

  private static final Duration KEEP_COUNTER = Duration.ofMinutes(2);

  private final BestEffortRedis redis;
  private final AlertProperties properties;
  private final Clock clock;

  SendRateLimit(BestEffortRedis redis, AlertProperties properties, Clock clock) {
    this.redis = redis;
    this.properties = properties;
    this.clock = clock;
  }

  /**
   * Counts one send against this minute. Without Redis every send is allowed: an alert that comes
   * too fast is better than none, and the channel's own limit still holds.
   */
  boolean tryAcquire() {
    String key = "flakelab:alerts:sent:" + clock.millis() / Duration.ofMinutes(1).toMillis();
    return redis
        .call(r -> r.execute(COUNT, List.of(key), String.valueOf(KEEP_COUNTER.toSeconds())))
        .map(sent -> sent <= properties.maxPerMinute())
        .orElse(true);
  }
}
