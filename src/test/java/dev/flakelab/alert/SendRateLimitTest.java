package dev.flakelab.alert;

import static org.assertj.core.api.Assertions.assertThat;

import dev.flakelab.redis.BestEffortRedis;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class SendRateLimitTest {

  @Container
  static final GenericContainer<?> redisServer =
      new GenericContainer<>("redis:8").withExposedPorts(6379);

  private static final Instant NOON = Instant.parse("2026-12-03T12:00:00Z");
  private static final AlertProperties TWO_A_MINUTE =
      new AlertProperties(3, Duration.ofDays(7), 2, 8, Duration.ofMinutes(1), null, null);

  private LettuceConnectionFactory connections;
  private BestEffortRedis redis;

  @BeforeEach
  void connect() {
    connections =
        new LettuceConnectionFactory(redisServer.getHost(), redisServer.getFirstMappedPort());
    connections.afterPropertiesSet();
    connections.start();
    redis = new BestEffortRedis(new StringRedisTemplate(connections), Duration.ofSeconds(10));
  }

  @AfterEach
  void disconnect() {
    connections.destroy();
  }

  @Test
  void allowsTheLimitInAMinuteThenWaitsForTheNext() {
    var thisMinute = new SendRateLimit(redis, TWO_A_MINUTE, at(NOON.plusSeconds(5)));
    var nextMinute = new SendRateLimit(redis, TWO_A_MINUTE, at(NOON.plusSeconds(65)));

    assertThat(List.of(thisMinute.tryAcquire(), thisMinute.tryAcquire(), thisMinute.tryAcquire()))
        .containsExactly(true, true, false);
    assertThat(nextMinute.tryAcquire()).isTrue();
  }

  @Test
  void countersExpire() {
    var limit = new SendRateLimit(redis, TWO_A_MINUTE, at(NOON.plus(Duration.ofHours(1))));
    limit.tryAcquire();

    Long ttl =
        new StringRedisTemplate(connections)
            .getExpire(
                "flakelab:alerts:sent:" + NOON.plus(Duration.ofHours(1)).getEpochSecond() / 60);
    assertThat(ttl).isBetween(1L, 120L);
  }

  private static Clock at(Instant instant) {
    return Clock.fixed(instant, ZoneOffset.UTC);
  }
}
