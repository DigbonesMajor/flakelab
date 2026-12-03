package dev.flakelab.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class BestEffortRedisTest {

  // nothing listens on port 1
  private final LettuceConnectionFactory nowhere =
      new LettuceConnectionFactory(
          new RedisStandaloneConfiguration("localhost", 1),
          LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(100)).build());

  @AfterEach
  void close() {
    nowhere.destroy();
  }

  @Test
  void failedCommandIsEmptyAndRedisIsLeftAloneForAWhile() {
    nowhere.afterPropertiesSet();
    nowhere.start();
    var redis = new BestEffortRedis(new StringRedisTemplate(nowhere), Duration.ofMinutes(1));
    AtomicInteger tries = new AtomicInteger();

    var first = redis.call(r -> tries.incrementAndGet() + r.opsForValue().get("key"));
    var second = redis.call(r -> tries.incrementAndGet() + r.opsForValue().get("key"));

    assertThat(first).isEmpty();
    assertThat(second).isEmpty();
    assertThat(tries).hasValue(1);
  }
}
